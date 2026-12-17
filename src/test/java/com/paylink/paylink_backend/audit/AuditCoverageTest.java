package com.paylink.paylink_backend.audit;

import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.dtos.CreateBillerServiceRequest;
import com.paylink.paylink_backend.biller.dtos.UpdateServiceStatusRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.biller.mappers.BillerServiceMapper;
import com.paylink.paylink_backend.biller.services.BillerService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.Promotion;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.TopUp;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.BillerServiceRepository;
import com.paylink.paylink_backend.common.repository.FeeRuleRepository;
import com.paylink.paylink_backend.common.repository.FeeTierRepository;
import com.paylink.paylink_backend.common.repository.LedgerEntryRepository;
import com.paylink.paylink_backend.common.repository.PromotionRepository;
import com.paylink.paylink_backend.common.repository.TopUpRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import com.paylink.paylink_backend.fee.FeeAdminController;
import com.paylink.paylink_backend.fee.FeeUpdateRequest;
import com.paylink.paylink_backend.fee.PromotionAdminController;
import com.paylink.paylink_backend.fee.PromotionCreateRequest;
import com.paylink.paylink_backend.wallet.PaymentRefInfo;
import com.paylink.paylink_backend.wallet.PaymentReferenceResolver;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditCoverageTest {

    @Mock
    private AuditService auditService;

    @Mock
    private WalletRepository walletRepository;
    @Mock
    private LedgerEntryRepository ledgerEntryRepository;
    @Mock
    private TopUpRepository topUpRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private PaymentReferenceResolver paymentReferenceResolver;

    @Mock
    private FeeRuleRepository feeRuleRepository;
    @Mock
    private FeeTierRepository feeTierRepository;
    @Mock
    private PromotionRepository promotionRepository;
    @Mock
    private BillerRepository billerRepository;
    @Mock
    private BillerDtoMapper billerDtoMapper;
    @Mock
    private BillerServiceMapper billerServiceMapper;
    @Mock
    private BillerServiceRepository billerServiceRepository;

    private WalletServiceImpl walletService;
    private FeeAdminController feeAdminController;
    private PromotionAdminController promotionAdminController;
    private BillerService billerService;

    @BeforeEach
    void setUp() {
        walletService = new WalletServiceImpl(
                walletRepository,
                ledgerEntryRepository,
                topUpRepository,
                userRepository,
                paymentReferenceResolver,
                auditService
        );
        feeAdminController = new FeeAdminController(
                feeRuleRepository,
                feeTierRepository,
                userRepository,
                auditService
        );
        promotionAdminController = new PromotionAdminController(
                promotionRepository,
                billerRepository,
                userRepository,
                auditService
        );
        billerService = new BillerService(
                billerDtoMapper,
                billerRepository,
                billerServiceMapper,
                billerServiceRepository,
                feeRuleRepository,
                userRepository,
                auditService
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void holdFunds_logsWalletHoldAudit() {
        Wallet wallet = wallet(1, 10, "CUSTOMER");
        when(paymentReferenceResolver.resolveByReference("PAY-1"))
                .thenReturn(new PaymentRefInfo(100L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("HOLD:PAYMENT:100")).thenReturn(false);
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("500.00"));

        walletService.holdFunds(10L, new BigDecimal("200.00"), "PAY-1");

        verify(auditService).log(
                eq(10L),
                eq("WALLET_HOLD"),
                eq("PAYMENT"),
                eq("100"),
                contains("200.00")
        );
    }

    @Test
    void holdFunds_idempotentReplay_doesNotDuplicateAuditLog() {
        Wallet wallet = wallet(1, 10, "CUSTOMER");
        when(paymentReferenceResolver.resolveByReference("PAY-1"))
                .thenReturn(new PaymentRefInfo(100L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("HOLD:PAYMENT:100")).thenReturn(true);

        walletService.holdFunds(10L, new BigDecimal("200.00"), "PAY-1");

        verify(auditService, never()).log(any(), any(), any(), any(), any());
    }

    @Test
    void captureHold_logsWalletCaptureAudit() {
        Wallet wallet = wallet(1, 10, "CUSTOMER");
        when(paymentReferenceResolver.resolveByReference("PAY-1"))
                .thenReturn(new PaymentRefInfo(100L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("CHARGE:PAYMENT:100")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 100L))
                .thenReturn(new BigDecimal("200.00"));

        walletService.captureHold("PAY-1");

        verify(auditService).log(
                isNull(),
                eq("WALLET_CAPTURE"),
                eq("PAYMENT"),
                eq("100"),
                contains("200.00")
        );
    }

    @Test
    void releaseHold_logsWalletReleaseAudit() {
        Wallet wallet = wallet(1, 10, "CUSTOMER");
        when(paymentReferenceResolver.resolveByReference("PAY-1"))
                .thenReturn(new PaymentRefInfo(100L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("RELEASE:PAYMENT:100")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 100L))
                .thenReturn(new BigDecimal("200.00"));

        walletService.releaseHold("PAY-1");

        verify(auditService).log(
                isNull(),
                eq("WALLET_RELEASE"),
                eq("PAYMENT"),
                eq("100"),
                contains("200.00")
        );
    }

    @Test
    void creditCommission_logsCommissionAudit() {
        Wallet agentWallet = wallet(2, 99, "AGENT");
        when(paymentReferenceResolver.resolveByReference("PAY-1"))
                .thenReturn(new PaymentRefInfo(100L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(99)).thenReturn(Optional.of(agentWallet));
        when(ledgerEntryRepository.existsByPostingKey("COMMISSION:PAYMENT:100:AGENT:99"))
                .thenReturn(false);

        walletService.creditCommission(99L, new BigDecimal("1.00"), "PAY-1");

        verify(auditService).log(
                isNull(),
                eq("WALLET_COMMISSION_CREDIT"),
                eq("PAYMENT"),
                eq("100"),
                contains("1.00")
        );
    }

    @Test
    void topUp_logsWalletTopUpAudit() {
        Wallet wallet = wallet(1, 10, "CUSTOMER");
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(topUpRepository.save(any(TopUp.class))).thenAnswer(inv -> {
            TopUp t = inv.getArgument(0);
            t.setTopUpId(500L);
            return t;
        });
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("500.00"));
        when(ledgerEntryRepository.calculateHeldBalance(1)).thenReturn(BigDecimal.ZERO);

        walletService.topUp(10, new TopUpRequest(
                new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null));

        verify(auditService).log(
                eq(10L),
                eq("WALLET_TOPUP"),
                eq("TOPUP"),
                eq("500"),
                contains("500.00")
        );
    }

    @Test
    void agentCashTopUp_logsAgentCashTopUpAuditWithAgentActor() {
        User agent = user(99, Role.AGENT, "agent@paylink.local");
        User customer = user(10, Role.CUSTOMER, "cust@paylink.local");
        Wallet customerWallet = wallet(1, 10, "CUSTOMER");

        when(userRepository.findById(99)).thenReturn(Optional.of(agent));
        when(userRepository.findById(10)).thenReturn(Optional.of(customer));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(customerWallet));
        when(topUpRepository.save(any(TopUp.class))).thenAnswer(inv -> {
            TopUp t = inv.getArgument(0);
            t.setTopUpId(501L);
            return t;
        });
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("300.00"));
        when(ledgerEntryRepository.calculateHeldBalance(1)).thenReturn(BigDecimal.ZERO);

        walletService.agentCashTopUp(99, 10, new BigDecimal("300.00"));

        verify(auditService).log(
                eq(99L),
                eq("WALLET_AGENT_CASH_TOPUP"),
                eq("TOPUP"),
                eq("501"),
                contains("300.00")
        );
    }

    @Test
    void updateFee_logsAdminFeeUpdateAudit() {
        authenticateAdmin(1, "admin@paylink.local");
        FeeRule rule = new FeeRule();
        rule.setId(5);
        rule.setRuleType("FIXED");
        rule.setFixedAmount(new BigDecimal("2.50"));

        when(feeRuleRepository.findById(5)).thenReturn(Optional.of(rule));
        when(feeRuleRepository.save(any(FeeRule.class))).thenAnswer(inv -> inv.getArgument(0));

        feeAdminController.updateFee(new FeeUpdateRequest(
                5, new BigDecimal("4.00"), null, null, null, "Q4 pricing adjustment"));

        verify(auditService).log(
                eq(1L),
                eq("FEE_RULE_UPDATED"),
                eq("FEE_RULE"),
                eq("5"),
                eq("Q4 pricing adjustment"),
                contains("2.50"),
                contains("4.00")
        );
    }

    @Test
    void createPromotion_logsAdminPromotionAudit() {
        authenticateAdmin(1, "admin@paylink.local");
        Biller biller = new Biller();
        biller.setId(2);
        biller.setCode("ELECTRO");

        when(billerRepository.findById(2)).thenReturn(Optional.of(biller));
        when(promotionRepository.save(any(Promotion.class))).thenAnswer(inv -> {
            Promotion p = inv.getArgument(0);
            p.setId(12);
            return p;
        });

        Instant now = Instant.now();
        promotionAdminController.createPromotion(new PromotionCreateRequest(
                2, "Zero Fee Promo", now.minusSeconds(60), now.plusSeconds(3600),
                true, "Holiday campaign"));

        verify(auditService).log(
                eq(1L),
                eq("PROMOTION_CREATED"),
                eq("PROMOTION"),
                eq("12"),
                eq("Holiday campaign"),
                isNull(),
                contains("Zero Fee Promo")
        );
    }

    @Test
    void billerMutations_logAdminAuditWithAuthenticatedAdmin() {
        authenticateAdmin(1, "admin@paylink.local");

        Biller biller = new Biller();
        biller.setId(7);
        biller.setCode("WATER");
        biller.setName("Water Co");
        biller.setIsActive(false);

        CreateBillerRequest createReq = new CreateBillerRequest(
                "Water Co", "water", "REST_JSON", 10, 30, "Onboard new utility biller");

        when(billerRepository.existsByCodeIgnoreCase("WATER")).thenReturn(false);
        when(billerDtoMapper.toEntity(createReq)).thenReturn(biller);
        when(billerRepository.save(any(Biller.class))).thenReturn(biller);
        when(billerDtoMapper.toDto(biller)).thenReturn(mock(BillerDto.class));

        billerService.createBiller(createReq);

        verify(auditService).log(
                eq(1L),
                eq("BILLER_CREATED"),
                eq("BILLER"),
                eq("7"),
                eq("Onboard new utility biller"),
                isNull(),
                contains("WATER")
        );

        when(billerRepository.findById(7)).thenReturn(Optional.of(biller));
        billerService.updateBillerStatus(7, true);

        verify(auditService).log(
                eq(1L),
                eq("BILLER_STATUS_UPDATED"),
                eq("BILLER"),
                eq("7"),
                contains("true"),
                eq("isActive=false"),
                eq("isActive=true")
        );

        CreateBillerRequest updateReq = new CreateBillerRequest(
                "Water Co Updated", "water", "SOAP_XML", 15, 45, "Switch integration protocol");
        when(billerRepository.existsByCodeIgnoreCaseAndIdNot("WATER", 7)).thenReturn(false);
        billerService.updateBiller(7, updateReq);

        verify(auditService).log(
                eq(1L),
                eq("BILLER_UPDATED"),
                eq("BILLER"),
                eq("7"),
                eq("Switch integration protocol"),
                contains("Water Co"),
                contains("SOAP_XML")
        );

        FeeRule feeRule = new FeeRule();
        feeRule.setId(1);
        CreateBillerServiceRequest svcReq = new CreateBillerServiceRequest(
                "WATER_BILL", "Water Bill", "UTILITIES",
                new BigDecimal("10.00"), new BigDecimal("5000.00"), 1);

        when(billerServiceRepository.existsByBiller_IdAndCodeIgnoreCase(7, "WATER_BILL"))
                .thenReturn(false);
        when(feeRuleRepository.findById(1)).thenReturn(Optional.of(feeRule));
        when(billerServiceRepository.save(any())).thenAnswer(inv -> {
            com.paylink.paylink_backend.common.entity.BillerService s = inv.getArgument(0);
            s.setId(20);
            return s;
        });

        billerService.createBillerService(7, svcReq);

        verify(auditService).log(
                eq(1L),
                eq("BILLER_SERVICE_CREATED"),
                eq("BILLER_SERVICE"),
                eq("20"),
                contains("WATER_BILL"),
                isNull(),
                contains("WATER_BILL")
        );

        com.paylink.paylink_backend.common.entity.BillerService existingSvc =
                new com.paylink.paylink_backend.common.entity.BillerService();
        existingSvc.setId(20);
        existingSvc.setBiller(biller);
        existingSvc.setCode("WATER_BILL");
        existingSvc.setIsActive(false);

        when(billerServiceRepository.findById(20)).thenReturn(Optional.of(existingSvc));
        billerService.updateBillerServiceStatus(7, 20, new UpdateServiceStatusRequest(true));

        verify(auditService).log(
                eq(1L),
                eq("BILLER_SERVICE_STATUS_UPDATED"),
                eq("BILLER_SERVICE"),
                eq("20"),
                contains("true"),
                eq("isActive=false"),
                eq("isActive=true")
        );
    }

    @Test
    void updateFee_withoutAuthenticatedAdmin_throwsUnauthorized() {
        SecurityContextHolder.clearContext();

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> feeAdminController.updateFee(
                        new FeeUpdateRequest(5, new BigDecimal("4.00"), null, null, null))
        );

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        verify(auditService, never()).log(any(), any(), any(), any(), any());
    }

    private void authenticateAdmin(Integer adminId, String email) {
        User admin = user(adminId, Role.ADMIN, email);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(email, null, List.of())
        );
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(admin));
    }

    private Wallet wallet(Integer walletId, Integer userId, String type) {
        Wallet wallet = new Wallet();
        wallet.setWalletId(walletId);
        wallet.setUserId(userId);
        wallet.setWalletType(type);
        wallet.setCurrency("EGP");
        return wallet;
    }

    private User user(Integer id, Role role, String email) {
        User user = new User();
        user.setUserId(id);
        user.setRole(role);
        user.setEmail(email);
        return user;
    }
}