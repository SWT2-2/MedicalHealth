USE his_auth;

CREATE TABLE login_captcha_challenge (
    id bigint NOT NULL AUTO_INCREMENT,
    captcha_id varchar(64) NOT NULL,
    captcha_code_hash varchar(128) NOT NULL,
    expires_at datetime(6) NOT NULL,
    consumed_at datetime(6),
    created_at datetime(6),
    updated_at datetime(6),
    created_by varchar(64),
    updated_by varchar(64),
    version bigint,
    PRIMARY KEY (id),
    UNIQUE KEY uk_login_captcha_challenge_captcha_id (captcha_id),
    KEY idx_login_captcha_challenge_expires_at (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
