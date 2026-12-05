-- Description and test frequency for the Control Library form and detail screens.
ALTER TABLE controls
    ADD COLUMN description    VARCHAR(1000),
    ADD COLUMN test_frequency VARCHAR(20) NOT NULL DEFAULT 'QUARTERLY'
               CHECK (test_frequency IN ('MONTHLY', 'QUARTERLY', 'SEMI_ANNUALLY', 'ANNUALLY'));
