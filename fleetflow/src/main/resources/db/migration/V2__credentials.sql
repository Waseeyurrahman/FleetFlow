CREATE TABLE credentials (
    actor_id BIGINT PRIMARY KEY REFERENCES actors(id),
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL
);
