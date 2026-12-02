-- Run ONLY in the isolated verification database. All rows are rolled back.
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE slot_key bigint; seat_key bigint;
BEGIN
 INSERT INTO slot(capacity,remaining,name,starts_at) VALUES(100,100,'schema-probe',timestamp '2099-01-01 00:00:00') RETURNING id INTO slot_key;
 INSERT INTO seat(label,reserved,slot_id) VALUES('probe-A',false,slot_key) RETURNING id INTO seat_key;
 BEGIN
  UPDATE slot SET remaining=-1 WHERE id=slot_key;
  RAISE EXCEPTION 'remaining constraint missing';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS remaining bounds'; END;
 BEGIN
  INSERT INTO slot(capacity,remaining,starts_at) VALUES(100,100,timestamp '2099-01-01 00:00:00');
  RAISE EXCEPTION 'slot uniqueness missing';
 EXCEPTION WHEN unique_violation THEN RAISE NOTICE 'PASS unique slot time'; END;
 BEGIN
  INSERT INTO seat(label,reserved,slot_id) VALUES('probe-A',false,slot_key);
  RAISE EXCEPTION 'seat label uniqueness missing';
 EXCEPTION WHEN unique_violation THEN RAISE NOTICE 'PASS unique seat label within slot'; END;
 INSERT INTO reservation(status,user_id,slot_id,seat_id) VALUES('HELD',-1,slot_key,seat_key);
 BEGIN
  INSERT INTO reservation(status,user_id,slot_id,seat_id) VALUES('CONFIRMED',-2,slot_key,seat_key);
  RAISE EXCEPTION 'active seat uniqueness missing';
 EXCEPTION WHEN unique_violation THEN RAISE NOTICE 'PASS unique active seat'; END;
 UPDATE reservation SET status='CANCELLED' WHERE seat_id=seat_key;
 INSERT INTO reservation(status,user_id,slot_id,seat_id) VALUES('HELD',-2,slot_key,seat_key);
 RAISE NOTICE 'PASS rebooking after cancellation';
END $$;
ROLLBACK;
