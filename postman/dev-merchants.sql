-- The three test shops that the Postman collection uses. Development only.
-- Start the backend once first (Flyway creates the tables), then, from the root of the project:
--   docker compose -f docker-compose-dev.yaml exec -T postgres psql -U root -d gateway < postman/dev-merchants.sql
-- Safe to run again. The database keeps only the hash of each key, as MerchantAuthService.hashApiKey does.
INSERT INTO merchant (status, name, api_key_hash)
VALUES ('ACTIVE',   'Dev shop A', encode(sha256('dev_key_shop_a'::bytea), 'hex')),
       ('ACTIVE',   'Dev shop B', encode(sha256('dev_key_shop_b'::bytea), 'hex')),
       ('INACTIVE', 'Dev shop C', encode(sha256('dev_key_shop_c'::bytea), 'hex'))
ON CONFLICT (api_key_hash) DO UPDATE SET status = EXCLUDED.status;
