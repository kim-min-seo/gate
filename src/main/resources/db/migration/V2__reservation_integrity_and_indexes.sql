ALTER TABLE slot ADD CONSTRAINT ck_slot_remaining CHECK(capacity > 0 AND remaining >= 0 AND remaining <= capacity);
CREATE UNIQUE INDEX ux_slot_starts_at ON slot(starts_at);
CREATE UNIQUE INDEX ux_seat_slot_label ON seat(slot_id,label);
CREATE UNIQUE INDEX ux_active_reservation_seat ON reservation(seat_id) WHERE seat_id IS NOT NULL AND status IN ('HELD','CONFIRMED');
CREATE INDEX ix_reservation_order_user ON reservation(order_id,user_id);
CREATE INDEX ix_reservation_slot_user_status ON reservation(slot_id,user_id,status);
CREATE INDEX ix_reservation_expiry ON reservation(expires_at) WHERE status='HELD';
CREATE INDEX ix_payment_user_approved ON payment(user_id,approved_at DESC);
CREATE INDEX ix_recovery_pending ON payment_recovery(next_attempt_at) WHERE status='PENDING';
