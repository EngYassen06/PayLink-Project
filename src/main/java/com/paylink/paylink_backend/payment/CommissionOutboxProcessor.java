package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.RabbitMqConfig;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.wallet.WalletService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class CommissionOutboxProcessor {

    private static final Logger log =
            LoggerFactory.getLogger(CommissionOutboxProcessor.class);

    private final PaymentRepository paymentRepository;
    private final WalletService walletService;

    public CommissionOutboxProcessor(
            PaymentRepository paymentRepository,
            WalletService walletService) {
        this.paymentRepository = paymentRepository;
        this.walletService = walletService;
    }

    @RabbitListener(queues = RabbitMqConfig.COMMISSION_PAYMENT_QUEUE)
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        if (event == null
                || event.paymentId() == null
                || event.agentId() == null
                || event.commissionAmount() == null
                || event.commissionAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        Payment payment = paymentRepository.findById(event.paymentId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found: " + event.paymentId()));

        walletService.creditCommission(
                event.agentId(),
                event.commissionAmount(),
                payment.getPaymentReference());

        log.debug("Credited commission {} to agent {} for payment {}",
                event.commissionAmount(), event.agentId(), payment.getPaymentReference());
    }
}