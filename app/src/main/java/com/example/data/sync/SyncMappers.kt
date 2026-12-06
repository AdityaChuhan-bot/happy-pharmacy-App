package com.example.data.sync

import com.example.data.local.AccountEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.LedgerTransactionEntity
import com.example.data.remote.AccountDto
import com.example.data.remote.AuditLogDto
import com.example.data.remote.BusinessSettingsDto
import com.example.data.remote.InvoiceDto
import com.example.data.remote.InvoiceItemDto
import com.example.data.remote.InvoiceWithItemsDto
import com.example.data.remote.LedgerTransactionDto
import com.example.domain.model.AccountCategory
import com.example.domain.model.AuditAction
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.PaymentMethod
import com.example.domain.model.SyncState
import com.example.domain.model.TransactionType

object SyncMappers {

    fun AccountEntity.toDto(): AccountDto = AccountDto(
        id = id,
        category = category.name,
        name = name,
        phone = phone,
        address = address,
        gstin = gstin,
        notes = notes,
        balancePaise = balancePaise,
        isActive = isActive,
        recordVersion = recordVersion,
        serverRevision = serverRevision,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    fun AccountDto.toEntity(): AccountEntity = AccountEntity(
        id = id,
        category = runCatching { AccountCategory.valueOf(category) }.getOrDefault(AccountCategory.CUSTOMER),
        name = name,
        phone = phone.orEmpty(),
        address = address.orEmpty(),
        gstin = gstin.orEmpty(),
        notes = notes.orEmpty(),
        balancePaise = balancePaise,
        isActive = isActive,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
        syncState = SyncState.SYNCED,
        recordVersion = recordVersion,
        serverRevision = serverRevision
    )

    fun LedgerTransactionEntity.toDto(): LedgerTransactionDto = LedgerTransactionDto(
        id = id,
        idempotencyKey = idempotencyKey.ifBlank { id },
        accountId = accountId,
        accountCategory = accountCategory.name,
        type = type.name,
        signedDeltaPaise = signedDeltaPaise,
        amountPaise = amountPaise,
        transactionDateMs = transactionDateMs,
        description = description,
        paymentMethod = paymentMethod.name,
        invoiceId = invoiceId,
        invoiceNumber = invoiceNumber,
        reversesTransactionId = reversesTransactionId,
        isReversed = isReversed,
        reversalReason = reversalReason,
        serverRevision = serverRevision,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    fun LedgerTransactionDto.toEntity(): LedgerTransactionEntity = LedgerTransactionEntity(
        id = id,
        idempotencyKey = idempotencyKey?.takeIf { it.isNotBlank() } ?: id,
        accountId = accountId,
        accountCategory = runCatching { AccountCategory.valueOf(accountCategory) }.getOrDefault(AccountCategory.CUSTOMER),
        type = runCatching { TransactionType.valueOf(type) }.getOrDefault(TransactionType.CUSTOMER_CREDIT),
        signedDeltaPaise = signedDeltaPaise,
        amountPaise = amountPaise,
        transactionDateMs = transactionDateMs,
        description = description.orEmpty(),
        paymentMethod = runCatching { PaymentMethod.valueOf(paymentMethod.orEmpty().ifBlank { "CASH" }) }.getOrDefault(PaymentMethod.CASH),
        invoiceId = invoiceId,
        invoiceNumber = invoiceNumber,
        reversesTransactionId = reversesTransactionId,
        isReversed = isReversed,
        reversalReason = reversalReason,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
        syncState = SyncState.SYNCED,
        serverRevision = serverRevision
    )

    fun InvoiceItemEntity.toDto(): InvoiceItemDto = InvoiceItemDto(
        id = id,
        invoiceId = invoiceId,
        serialNo = serialNo,
        productName = productName,
        packSize = packSize,
        hsnCode = hsnCode,
        batchNo = batchNo,
        expiryText = expiryText,
        quantity = quantity,
        mrpPaise = mrpPaise,
        discountBps = discountBps,
        sgstBps = sgstBps,
        cgstBps = cgstBps,
        grossPaise = grossPaise,
        discountPaise = discountPaise,
        netAmountPaise = netAmountPaise,
        taxablePaise = taxablePaise,
        sgstPaise = sgstPaise,
        cgstPaise = cgstPaise
    )

    fun InvoiceItemDto.toEntity(): InvoiceItemEntity = InvoiceItemEntity(
        id = id,
        invoiceId = invoiceId,
        serialNo = serialNo,
        productName = productName,
        packSize = packSize.orEmpty(),
        hsnCode = hsnCode.orEmpty(),
        batchNo = batchNo.orEmpty(),
        expiryText = expiryText.orEmpty(),
        quantity = quantity,
        mrpPaise = mrpPaise,
        discountBps = discountBps,
        sgstBps = sgstBps,
        cgstBps = cgstBps,
        grossPaise = grossPaise,
        discountPaise = discountPaise,
        netAmountPaise = netAmountPaise,
        taxablePaise = taxablePaise,
        sgstPaise = sgstPaise,
        cgstPaise = cgstPaise
    )

    fun InvoiceWithItems.toDto(): InvoiceWithItemsDto = InvoiceWithItemsDto(
        invoice = InvoiceDto(
            id = invoice.id,
            idempotencyKey = invoice.idempotencyKey.ifBlank { invoice.id },
            invoiceNumber = invoice.invoiceNumber,
            provisionalNumber = invoice.provisionalNumber,
            status = invoice.status.name,
            isProvisional = invoice.isProvisional,
            invoiceDateMs = invoice.invoiceDateMs,
            customerAccountId = invoice.customerAccountId,
            patientName = invoice.patientName,
            patientAddress = invoice.patientAddress,
            patientPhone = invoice.patientPhone,
            doctorName = invoice.doctorName,
            doctorRegNo = invoice.doctorRegNo,
            subTotalPaise = invoice.subTotalPaise,
            discountTotalPaise = invoice.discountTotalPaise,
            taxableTotalPaise = invoice.taxableTotalPaise,
            sgstTotalPaise = invoice.sgstTotalPaise,
            cgstTotalPaise = invoice.cgstTotalPaise,
            roundOffPaise = invoice.roundOffPaise,
            grandTotalPaise = invoice.grandTotalPaise,
            amountInWords = invoice.amountInWords,
            remark = invoice.remark,
            postedToLedger = invoice.postedToLedger,
            ledgerTransactionId = invoice.ledgerTransactionId,
            cancelledAtMs = invoice.cancelledAtMs,
            cancellationReason = invoice.cancellationReason,
            reversalTransactionId = invoice.reversalTransactionId,
            serverRevision = invoice.serverRevision,
            createdAtMs = invoice.createdAtMs
        ),
        items = items.map { it.toDto() }
    )

    fun InvoiceWithItemsDto.toEntities(): Pair<InvoiceEntity, List<InvoiceItemEntity>> {
        val inv = InvoiceEntity(
            id = invoice.id,
            invoiceNumber = invoice.invoiceNumber,
            invoiceDateMs = invoice.invoiceDateMs,
            customerAccountId = invoice.customerAccountId,
            patientName = invoice.patientName,
            patientAddress = invoice.patientAddress.orEmpty(),
            patientPhone = invoice.patientPhone.orEmpty(),
            doctorName = invoice.doctorName.orEmpty(),
            doctorRegNo = invoice.doctorRegNo.orEmpty(),
            subTotalPaise = invoice.subTotalPaise,
            discountTotalPaise = invoice.discountTotalPaise,
            taxableTotalPaise = invoice.taxableTotalPaise,
            sgstTotalPaise = invoice.sgstTotalPaise,
            cgstTotalPaise = invoice.cgstTotalPaise,
            roundOffPaise = invoice.roundOffPaise,
            grandTotalPaise = invoice.grandTotalPaise,
            amountInWords = invoice.amountInWords.orEmpty(),
            remark = invoice.remark.orEmpty(),
            postedToLedger = invoice.postedToLedger,
            ledgerTransactionId = invoice.ledgerTransactionId,
            createdAtMs = invoice.createdAtMs,
            syncState = SyncState.SYNCED,
            status = runCatching { InvoiceStatus.valueOf(invoice.status.orEmpty().ifBlank { "FINAL" }) }.getOrDefault(InvoiceStatus.FINAL),
            isProvisional = invoice.isProvisional,
            provisionalNumber = invoice.provisionalNumber,
            cancelledAtMs = invoice.cancelledAtMs,
            cancellationReason = invoice.cancellationReason,
            reversalTransactionId = invoice.reversalTransactionId,
            idempotencyKey = invoice.idempotencyKey?.takeIf { it.isNotBlank() } ?: invoice.id,
            serverRevision = invoice.serverRevision
        )
        return inv to items.map { it.toEntity() }
    }

    fun BusinessSettingsEntity.toDto(): BusinessSettingsDto = BusinessSettingsDto(
        businessName = businessName,
        addressLine1 = addressLine1,
        addressLine2 = addressLine2,
        phone = phone,
        gstin = gstin,
        drugLicenceNo = drugLicenceNo,
        invoicePrefix = invoicePrefix,
        nextInvoiceSequence = nextInvoiceSequence,
        invoiceSequencePadding = invoiceSequencePadding,
        defaultSgstBps = defaultSgstBps,
        defaultCgstBps = defaultCgstBps,
        upiId = upiId,
        upiPayeeName = upiPayeeName,
        showPaymentQr = showPaymentQr,
        dynamicQrAmount = dynamicQrAmount,
        termsText = termsText,
        footerGreeting = footerGreeting,
        recordVersion = recordVersion,
        serverRevision = serverRevision,
        updatedAtMs = updatedAtMs
    )

    fun BusinessSettingsDto.toEntity(): BusinessSettingsEntity = BusinessSettingsEntity(
        id = 1,
        businessName = businessName,
        addressLine1 = addressLine1.orEmpty(),
        addressLine2 = addressLine2.orEmpty(),
        phone = phone.orEmpty(),
        gstin = gstin.orEmpty(),
        drugLicenceNo = drugLicenceNo.orEmpty(),
        invoicePrefix = invoicePrefix.orEmpty().ifBlank { "HP" },
        nextInvoiceSequence = nextInvoiceSequence,
        invoiceSequencePadding = invoiceSequencePadding,
        defaultSgstBps = defaultSgstBps,
        defaultCgstBps = defaultCgstBps,
        upiId = upiId.orEmpty(),
        upiPayeeName = upiPayeeName.orEmpty(),
        showPaymentQr = showPaymentQr,
        dynamicQrAmount = dynamicQrAmount,
        termsText = termsText.orEmpty(),
        footerGreeting = footerGreeting.orEmpty(),
        updatedAtMs = updatedAtMs,
        recordVersion = recordVersion,
        serverRevision = serverRevision
    )

    fun AuditLogEntity.toDto(): AuditLogDto = AuditLogDto(
        id = id,
        action = action.name,
        entityType = entityType,
        entityId = entityId,
        summary = summary,
        beforeJson = beforeJson,
        afterJson = afterJson,
        serverRevision = serverRevision,
        timestampMs = timestampMs
    )

    fun AuditLogDto.toEntity(): AuditLogEntity = AuditLogEntity(
        id = id,
        action = runCatching { AuditAction.valueOf(action) }.getOrDefault(AuditAction.TXN_CREATED),
        entityType = entityType,
        entityId = entityId,
        summary = summary.orEmpty(),
        beforeJson = beforeJson,
        afterJson = afterJson,
        timestampMs = timestampMs,
        serverRevision = serverRevision
    )
}
