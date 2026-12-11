CREATE INDEX IF NOT EXISTS idx_venues_city ON venues(city_municipality, province_region);
CREATE INDEX IF NOT EXISTS idx_restrooms_venue ON restrooms(venue_id);
CREATE INDEX IF NOT EXISTS idx_restrooms_status ON restrooms(verification_status, bidet_status);
CREATE INDEX IF NOT EXISTS idx_reviews_restroom ON reviews(restroom_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reports_restroom_status ON status_reports(restroom_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_logs(created_at DESC);
