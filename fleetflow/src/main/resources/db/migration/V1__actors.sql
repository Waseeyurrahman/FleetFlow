CREATE TABLE actors (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_role VARCHAR(16) NOT NULL CHECK (actor_role IN ('CUSTOMER','RIDER','RESTAURANT','ADMIN')),
    lat DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng DOUBLE PRECISION NOT NULL CHECK (lng BETWEEN -180 AND 180),
    capacity INTEGER NOT NULL CHECK (capacity >= 0),
    active_orders INTEGER NOT NULL DEFAULT 0 CHECK (active_orders BETWEEN 0 AND capacity),
    CHECK ((actor_role = 'RIDER' AND capacity > 0) OR (actor_role <> 'RIDER' AND capacity = 0))
);
