-- The bank's own id for the payment: capture, void and refund send it back. Null until the bank approves.
ALTER TABLE payment_order ADD COLUMN acquirer_reference varchar(255);
