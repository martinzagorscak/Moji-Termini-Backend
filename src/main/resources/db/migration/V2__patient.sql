CREATE TABLE patient
(
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    oib_encrypted VARCHAR(255) NOT NULL, -- AES-GCM ciphertext, Base64 (IV included); plain OIB until M18
    oib_hash      CHAR(64)     NOT NULL UNIQUE -- HMAC-SHA256 for lookups/uniqueness; plain SHA-256 until M18
);
