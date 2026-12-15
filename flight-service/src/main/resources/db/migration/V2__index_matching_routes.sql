CREATE INDEX IF NOT EXISTS idx_routes_active_user_date
    ON routes (user_id, flight_date) WHERE is_active;

CREATE INDEX IF NOT EXISTS idx_routes_active_airports_date
    ON routes (departure_airport, arrival_airport, flight_date) WHERE is_active;
