-- Separate database for the backend tests, so tests never write to the development database.
-- Runs automatically only on a fresh volume. For an existing volume run once:
--   docker compose --env-file .env exec db createdb -U cogni cogniforge_test
CREATE DATABASE cogniforge_test OWNER cogni;
