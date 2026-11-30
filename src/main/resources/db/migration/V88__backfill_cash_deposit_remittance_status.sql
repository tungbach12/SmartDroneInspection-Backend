UPDATE service_requests
SET deposit_remittance_status = 'PENDING_REMITTANCE'
WHERE deposit_status = 'PAID'
  AND deposit_method = 'CASH'
  AND deposit_remittance_status = 'NOT_REQUIRED';
