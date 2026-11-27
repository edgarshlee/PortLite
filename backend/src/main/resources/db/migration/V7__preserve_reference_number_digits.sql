CREATE FUNCTION pad_reference_number(number BIGINT, minimum_width INTEGER)
RETURNS TEXT
LANGUAGE SQL IMMUTABLE STRICT
AS $$
    SELECT lpad(number::text, greatest(length(number::text), minimum_width), '0');
$$;

ALTER TABLE booking
    ALTER COLUMN booking_no TYPE VARCHAR(22),
    ALTER COLUMN booking_no SET DEFAULT 'BK-' || pad_reference_number(nextval('booking_no_seq'), 6);

ALTER TABLE shipment
    ALTER COLUMN shipment_no TYPE VARCHAR(22),
    ALTER COLUMN shipment_no SET DEFAULT 'SH-' || pad_reference_number(nextval('shipment_no_seq'), 6),
    ALTER COLUMN carrier_booking_ref TYPE VARCHAR(22),
    ALTER COLUMN carrier_booking_ref SET DEFAULT 'PLC' || pad_reference_number(nextval('carrier_booking_ref_seq'), 7);
