package com.key.orderservice.saga;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates the distributed order saga by persisting and updating {@link SagaInstance}
 * records as each step completes or fails. Tracks payment, invoice, and delivery completion
 * flags and transitions saga status through IN_PROGRESS, COMPLETED, COMPENSATING, and
 * COMPENSATED lifecycle states.
 *
 * <pre>
 * Happy-path saga progression
 * .... ORDER_CREATED (IN_PROGRESS)
 * ....   |
 * ....   v
 * .... PAYMENT_COMPLETED + INVOICE_CREATED + DELIVERY_CREATED
 * ....   |
 * ....   v
 * .... SAGA_COMPLETED (COMPLETED)
 *
 * Failure path
 * .... Any step fails
 * ....   |
 * ....   v
 * .... COMPENSATING -> compensation -> COMPENSATED
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SagaOrchestratorService {

    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_COMPENSATING = "COMPENSATING";
    public static final String STATUS_COMPENSATED = "COMPENSATED";

    private final SagaInstanceRepository sagaInstanceRepository;

    /**
     * Initializes a new saga instance when an order is created. Sets the current step to
     * ORDER_CREATED, status to IN_PROGRESS, and all completion flags to false.
     *
     * @param orderId the newly created order's primary key
     *
     * <pre>
     * onOrderCreated flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... save(orderId, "ORDER_CREATED", IN_PROGRESS, false, false, false)
     * ....   |
     * ....   v
     * .... Persist SagaInstance via repository
     * </pre>
     */
    @Transactional
    public void onOrderCreated(Long orderId) {
        save(orderId, "ORDER_CREATED", STATUS_IN_PROGRESS, false, false, false);
    }

    /**
     * Records successful payment for the order saga. Marks payment as completed, advances
     * the current step to PAYMENT_COMPLETED, and attempts to mark the saga COMPLETED if
     * invoice and delivery are also done.
     *
     * @param orderId the order whose payment succeeded
     *
     * <pre>
     * onPaymentCompleted flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setPaymentCompleted(true), step=PAYMENT_COMPLETED, status=IN_PROGRESS
     * ....   |
     * ....   v
     * .... tryMarkCompleted(saga)
     * ....   |
     * ....   v
     * .... sagaInstanceRepository.save(saga)
     * </pre>
     */
    @Transactional
    public void onPaymentCompleted(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setPaymentCompleted(true);
        saga.setCurrentStep("PAYMENT_COMPLETED");
        saga.setStatus(STATUS_IN_PROGRESS);
        tryMarkCompleted(saga);
        sagaInstanceRepository.save(saga);
        log.info("Saga orderId={} payment completed", orderId);
    }

    /**
     * Records payment failure and transitions the saga into COMPENSATING state so that
     * {@link SagaCompensationService} can undo prior steps.
     *
     * @param orderId the order whose payment failed
     *
     * <pre>
     * onPaymentFailed flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setCurrentStep("PAYMENT_FAILED"), status=COMPENSATING
     * ....   |
     * ....   v
     * .... sagaInstanceRepository.save(saga)
     * </pre>
     */
    @Transactional
    public void onPaymentFailed(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setCurrentStep("PAYMENT_FAILED");
        saga.setStatus(STATUS_COMPENSATING);
        sagaInstanceRepository.save(saga);
        log.warn("Saga orderId={} payment failed — compensating", orderId);
    }

    /**
     * Records successful invoice creation for the order saga. Marks invoice as completed,
     * advances the step to INVOICE_CREATED, and attempts to mark the saga COMPLETED.
     *
     * @param orderId the order for which the invoice was created
     *
     * <pre>
     * onInvoiceCreated flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setInvoiceCompleted(true), step=INVOICE_CREATED
     * ....   |
     * ....   v
     * .... tryMarkCompleted(saga) -> save
     * </pre>
     */
    @Transactional
    public void onInvoiceCreated(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setInvoiceCompleted(true);
        saga.setCurrentStep("INVOICE_CREATED");
        tryMarkCompleted(saga);
        sagaInstanceRepository.save(saga);
        log.info("Saga orderId={} invoice created", orderId);
    }

    /**
     * Records successful delivery creation for the order saga. Marks delivery as completed,
     * advances the step to DELIVERY_CREATED, and attempts to mark the saga COMPLETED.
     *
     * @param orderId the order for which delivery was scheduled
     *
     * <pre>
     * onDeliveryCreated flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setDeliveryCompleted(true), step=DELIVERY_CREATED
     * ....   |
     * ....   v
     * .... tryMarkCompleted(saga) -> save
     * </pre>
     */
    @Transactional
    public void onDeliveryCreated(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setDeliveryCompleted(true);
        saga.setCurrentStep("DELIVERY_CREATED");
        tryMarkCompleted(saga);
        sagaInstanceRepository.save(saga);
        log.info("Saga orderId={} delivery created", orderId);
    }

    /**
     * Records invoice creation failure and transitions the saga into COMPENSATING state.
     *
     * @param orderId the order whose invoice step failed
     *
     * <pre>
     * onInvoiceFailed flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setCurrentStep("INVOICE_FAILED"), status=COMPENSATING
     * ....   |
     * ....   v
     * .... sagaInstanceRepository.save(saga)
     * </pre>
     */
    @Transactional
    public void onInvoiceFailed(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setCurrentStep("INVOICE_FAILED");
        saga.setStatus(STATUS_COMPENSATING);
        sagaInstanceRepository.save(saga);
        log.warn("Saga orderId={} invoice failed — compensating", orderId);
    }

    /**
     * Records delivery creation failure and transitions the saga into COMPENSATING state.
     *
     * @param orderId the order whose delivery step failed
     *
     * <pre>
     * onDeliveryFailed flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setCurrentStep("DELIVERY_FAILED"), status=COMPENSATING
     * ....   |
     * ....   v
     * .... sagaInstanceRepository.save(saga)
     * </pre>
     */
    @Transactional
    public void onDeliveryFailed(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setCurrentStep("DELIVERY_FAILED");
        saga.setStatus(STATUS_COMPENSATING);
        sagaInstanceRepository.save(saga);
        log.warn("Saga orderId={} delivery failed — compensating", orderId);
    }

    /**
     * Marks saga compensation as finished after stock has been released. Sets the step to
     * STOCK_RELEASED and status to COMPENSATED.
     *
     * @param orderId the order whose compensation completed
     *
     * <pre>
     * onCompensationCompleted flow
     * .... Receive orderId
     * ....   |
     * ....   v
     * .... getOrCreate(orderId)
     * ....   |
     * ....   v
     * .... setCurrentStep("STOCK_RELEASED"), status=COMPENSATED
     * ....   |
     * ....   v
     * .... sagaInstanceRepository.save(saga)
     * </pre>
     */
    @Transactional
    public void onCompensationCompleted(Long orderId) {
        SagaInstance saga = getOrCreate(orderId);
        saga.setCurrentStep("STOCK_RELEASED");
        saga.setStatus(STATUS_COMPENSATED);
        sagaInstanceRepository.save(saga);
        log.info("Saga orderId={} compensation completed", orderId);
    }

    /**
     * Checks whether payment, invoice, and delivery are all completed; if so, sets saga
     * status to COMPLETED and current step to SAGA_COMPLETED.
     *
     * @param saga the saga instance to evaluate (mutated in place)
     *
     * <pre>
     * tryMarkCompleted flow
     * .... Inspect saga completion flags
     * ....   |
     * ....   v
     * .... payment && invoice && delivery all true?
     * ....   |
     * ....   +--> no: return (unchanged)
     * ....   |
     * ....   v (yes)
     * .... setStatus(COMPLETED), setCurrentStep(SAGA_COMPLETED)
     * </pre>
     */
    private void tryMarkCompleted(SagaInstance saga) {
        if (saga.isPaymentCompleted() && saga.isInvoiceCompleted() && saga.isDeliveryCompleted()) {
            saga.setStatus(STATUS_COMPLETED);
            saga.setCurrentStep("SAGA_COMPLETED");
            log.info("Saga orderId={} completed successfully", saga.getOrderId());
        }
    }

    /**
     * Loads an existing {@link SagaInstance} for the given order or builds a new in-memory
     * instance with default ORDER_CREATED step and IN_PROGRESS status if none exists yet.
     *
     * @param orderId the order primary key
     * @return existing or newly built saga instance (not persisted until caller saves)
     *
     * <pre>
     * getOrCreate flow
     * .... sagaInstanceRepository.findByOrderId(orderId)
     * ....   |
     * ....   +--> found: return existing SagaInstance
     * ....   |
     * ....   v (empty)
     * .... Build SagaInstance.builder()
     * ....   .orderId(orderId)
     * ....   .currentStep("ORDER_CREATED")
     * ....   .status(IN_PROGRESS)
     * ....   .build()
     * </pre>
     */
    private SagaInstance getOrCreate(Long orderId) {
        return sagaInstanceRepository.findByOrderId(orderId)
                .orElse(SagaInstance.builder()
                        .orderId(orderId)
                        .currentStep("ORDER_CREATED")
                        .status(STATUS_IN_PROGRESS)
                        .build());
    }

    /**
     * Creates or updates a saga instance with explicit step, status, and completion flags,
     * then persists it to the repository.
     *
     * @param orderId the order primary key
     * @param step the current saga step name
     * @param status the saga status constant
     * @param paymentCompleted whether payment step is complete
     * @param invoiceCompleted whether invoice step is complete
     * @param deliveryCompleted whether delivery step is complete
     *
     * <pre>
     * save flow
     * .... findByOrderId(orderId) or new builder
     * ....   |
     * ....   v
     * .... Apply step, status, completion flags
     * ....   |
     * ....   v
     * .... sagaInstanceRepository.save(saga)
     * ....   |
     * ....   v
     * .... Log orderId, step, status
     * </pre>
     */
    private void save(Long orderId, String step, String status,
                      boolean paymentCompleted, boolean invoiceCompleted, boolean deliveryCompleted) {
        SagaInstance saga = sagaInstanceRepository.findByOrderId(orderId)
                .orElse(SagaInstance.builder().orderId(orderId).build());
        saga.setCurrentStep(step);
        saga.setStatus(status);
        saga.setPaymentCompleted(paymentCompleted);
        saga.setInvoiceCompleted(invoiceCompleted);
        saga.setDeliveryCompleted(deliveryCompleted);
        sagaInstanceRepository.save(saga);
        log.info("Saga orderId={} step={} status={}", orderId, step, status);
    }
}
