
package com.paylink.paylink_backend.biller.services;

import com.paylink.paylink_backend.biller.dtos.BillInquiryException;
import com.paylink.paylink_backend.biller.dtos.BillInquiryRequest;
import com.paylink.paylink_backend.biller.dtos.BillInquiryResponse;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.Promotion;
import com.paylink.paylink_backend.common.entity.ServiceInputField;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.BillerServiceRepository;
import com.paylink.paylink_backend.common.repository.PromotionRepository;
import com.paylink.paylink_backend.fee.FeeService;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.UnsupportedBillerException;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Read-only bill inquiry. Deliberately has NO dependency on WalletService,
 * LedgerEntry repositories or PaymentRepository, so it cannot touch balances or ledger.
 */
@Service
public class BillInquiryService {

    private static final long DEFAULT_TIMEOUT_MILLIS = 10_000;

    private final BillerRepository billerRepository;
    private final BillerServiceRepository billerServiceRepository;
    private final PromotionRepository promotionRepository;
    private final BillerGateway billerGateway;
    private final FeeService feeService;
    private final TransactionTemplate readOnlyTx;
    private final long timeoutMillis;

    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "bill-inquiry");
        t.setDaemon(true);
        return t;
    });

    @Autowired
    public BillInquiryService(
            BillerRepository billerRepository,
            BillerServiceRepository billerServiceRepository,
            PromotionRepository promotionRepository,
            BillerGateway billerGateway,
            FeeService feeService,
            PlatformTransactionManager transactionManager) {
        this(billerRepository, billerServiceRepository, promotionRepository,
                billerGateway, feeService, transactionManager, DEFAULT_TIMEOUT_MILLIS);
    }

    public BillInquiryService(
            BillerRepository billerRepository,
            BillerServiceRepository billerServiceRepository,
            PromotionRepository promotionRepository,
            BillerGateway billerGateway,
            FeeService feeService,
            PlatformTransactionManager transactionManager,
            long timeoutMillis) {
        this.billerRepository = billerRepository;
        this.billerServiceRepository = billerServiceRepository;
        this.promotionRepository = promotionRepository;
        this.billerGateway = billerGateway;
        this.feeService = feeService;
        this.timeoutMillis = timeoutMillis;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setReadOnly(true);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public BillInquiryResponse inquire(BillInquiryRequest request) {

        PreparedInquiry prepared = readOnlyTx.execute(status -> prepare(request));

        BillerAdapter.BillerInquiryResponse bill = callAdapter(prepared);
        BigDecimal billAmount = extractAmount(bill);

        FeeQuote quote = readOnlyTx.execute(
                status -> quote(prepared.serviceId(), prepared.billerId(), billAmount));

        return new BillInquiryResponse(
                prepared.billerCode(),
                prepared.serviceId(),
                bill.customerName(),
                bill.billerReference(),
                billAmount,
                quote.fee(),
                billAmount.add(quote.fee()),
                bill.currency() != null ? bill.currency() : "EGP",
                quote.promotionApplied()
        );
    }

    private static boolean isBatchOnly(Biller biller) {
        String type = biller.getIntegrationType();
        return type != null && type.toUpperCase(Locale.ROOT).startsWith("BATCH");
    }


    private PreparedInquiry prepare(BillInquiryRequest request) {
        Biller biller = billerRepository.findById(request.billerId())
                .orElseThrow(() -> new BillInquiryException(
                        HttpStatus.NOT_FOUND, "Biller not found"));

        BillerService service = billerServiceRepository.findById(request.serviceId())
                .orElseThrow(() -> new BillInquiryException(
                        HttpStatus.NOT_FOUND, "Service not found"));

        if (!service.getBiller().getId().equals(biller.getId())) {
            throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                    "Service does not belong to the selected biller");
        }
        if (!Boolean.TRUE.equals(biller.getIsActive())) {
            throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Biller is not active");
        }
        if (!Boolean.TRUE.equals(service.getIsActive())) {
            throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Service is not active");
        }
        if (isBatchOnly(biller)) {
            throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Biller " + biller.getCode()
                            + " is batch-only and does not support live bill inquiry");
        }

        String customerReference = validateInputs(service, biller.getCode(), request.inputValues());

        if ("TOPUPNET".equalsIgnoreCase(biller.getCode()) && request.amount() == null) {
            throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                    "Amount is required for TopUpNet inquiry");
        }
        return new PreparedInquiry(
                biller.getId(),
                service.getId(),
                biller.getCode(),
                customerReference,
                request.amount()
        );
    }

    private String validateInputs(BillerService service, String billerCode,
                                  Map<Integer, String> inputValues) {

        Map<Integer, String> values = inputValues == null ? Map.of() : inputValues;
        List<ServiceInputField> activeFields = service.getInputFields() == null
                ? List.of()
                : service.getInputFields().stream()
                .filter(f -> Boolean.TRUE.equals(f.getIsActive()))
                .toList();

        Set<Integer> activeIds = new HashSet<>();
        activeFields.forEach(f -> activeIds.add(f.getId()));
        for (Integer fieldId : values.keySet()) {
            if (!activeIds.contains(fieldId)) {
                throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                        "Unknown input field: " + fieldId);
            }
        }

        String expectedKey = customerReferenceKey(billerCode);
        String customerReference = null;

        for (ServiceInputField field : activeFields) {
            String raw = values.get(field.getId());
            String value = raw == null ? null : raw.trim();

            if (value == null || value.isEmpty()) {
                if (Boolean.TRUE.equals(field.getIsRequired())) {
                    throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                            field.getLabel() + " is required");
                }
                continue;
            }
            String pattern = field.getValidationPattern();
            if (pattern != null && !pattern.isBlank() && !value.matches(pattern)) {
                throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                        field.getLabel() + " has an invalid format");
            }
            if (field.getFieldKey().equals(expectedKey)) {
                customerReference = value;
            }
        }

        if (customerReference == null) {
            throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                    "Required field '" + expectedKey + "' is missing for this service");
        }
        if ("TOPUPNET".equalsIgnoreCase(billerCode)
                && !customerReference.matches("^01[0125][0-9]{8}$")) {
            throw new BillInquiryException(HttpStatus.BAD_REQUEST,
                    "Phone number has an invalid Egyptian mobile format");
        }
        return customerReference;
    }

    private String customerReferenceKey(String billerCode) {
        return switch (billerCode.toUpperCase(Locale.ROOT)) {
            case "ELECTROCO" -> "meter_number";
            case "AQUACO" -> "billId";
            case "TOPUPNET" -> "phone_number";
            default -> throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Biller " + billerCode + " does not support live bill inquiry");
        };
    }

    // ------------------------------------------------------------------- adapter

    private BillerAdapter.BillerInquiryResponse callAdapter(PreparedInquiry prepared) {
        BillerAdapter.BillerInquiryRequest adapterRequest = new BillerAdapter.BillerInquiryRequest(
                prepared.billerCode(),
                prepared.customerReference(),
                prepared.requestedAmount()
        );

        Future<BillerAdapter.BillerInquiryResponse> future =
                executor.submit(() -> billerGateway.inquire(adapterRequest));
        try {
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new BillInquiryException(HttpStatus.GATEWAY_TIMEOUT,
                    "Biller did not respond within " + (timeoutMillis / 1000) + " seconds");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new BillInquiryException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Bill inquiry was interrupted");
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof UnsupportedBillerException) {
                throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Biller does not support live bill inquiry");
            }
            throw new BillInquiryException(HttpStatus.BAD_GATEWAY,
                    "Biller inquiry failed");
        }
    }

    private BigDecimal extractAmount(BillerAdapter.BillerInquiryResponse bill) {
        if (bill == null) {
            throw new BillInquiryException(HttpStatus.BAD_GATEWAY, "Empty response from biller");
        }
        String status = bill.status() == null ? "" : bill.status();
        if (status.startsWith("FAILED")) {
            String reason = status.length() > 7 ? status.substring(7).trim() : "Inquiry rejected";
            throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Biller rejected the inquiry: " + reason);
        }
        if (status.startsWith("UNKNOWN") || bill.amount() == null) {
            throw new BillInquiryException(HttpStatus.BAD_GATEWAY,
                    "Biller is unavailable or returned an unreadable response");
        }
        BigDecimal amount = bill.amount().setScale(2, RoundingMode.HALF_UP);
        if (amount.signum() <= 0) {
            throw new BillInquiryException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "There is no outstanding amount for this bill");
        }
        return amount;
    }

    // ----------------------------------------------------------------------- fee

    private FeeQuote quote(Integer serviceId, Integer billerId, BigDecimal billAmount) {
        BillerService service = billerServiceRepository.findById(serviceId)
                .orElseThrow(() -> new BillInquiryException(
                        HttpStatus.NOT_FOUND, "Service not found"));

        Instant now = Instant.now();
        Promotion promotion = promotionRepository
                .findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                        billerId, now, now)
                .orElse(null);

        if (promotion != null) {
            return new FeeQuote(BigDecimal.ZERO.setScale(2), true);
        }
        BigDecimal fee = feeService.calculateFee(service.getFeeRule(), billAmount).feeAmount();
        return new FeeQuote(fee, false);
    }

    private record PreparedInquiry(
            Integer billerId,
            Integer serviceId,
            String billerCode,
            String customerReference,
            BigDecimal requestedAmount
    ) {}

    private record FeeQuote(BigDecimal fee, boolean promotionApplied) {}
}
