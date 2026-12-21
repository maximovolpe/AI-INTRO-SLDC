-- Prefix search (Increment 25, Assumption 18) runs "column LIKE 'value%'" on the normalised VIN, license plate and
-- phone. PostgreSQL can answer such a pattern from a b-tree only when the index uses the C collation or a pattern
-- operator class; the plain indexes of V1 use the database collation (en_US.utf8 in the official image), so they
-- support equality, ordering and uniqueness but not LIKE prefixes. These indexes add the pattern operator class and
-- leave the V1 indexes untouched (uk_vehicle_vin still enforces VIN uniqueness).
--
-- PostgreSQL only: operator classes are not portable SQL. db/vendor/h2 holds the H2 counterpart of this version, a
-- no-op, because H2 already uses its ordinary indexes for LIKE prefixes. Both files carry the same version so the
-- schema history is identical on both databases.
CREATE INDEX idx_vehicle_vin_prefix ON vehicle (vin varchar_pattern_ops);
CREATE INDEX idx_vehicle_license_plate_prefix ON vehicle (license_plate varchar_pattern_ops);
CREATE INDEX idx_customer_phone_prefix ON customer (phone varchar_pattern_ops);
