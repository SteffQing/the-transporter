-- Starter pickup points in Lokoja. Coordinates are approximate placeholders:
-- verify each one on the ground before launch.
INSERT INTO pickup_points (name, area, city, location) VALUES
    ('Lokoja Main Market', 'Old Market', 'Lokoja', ST_GeogFromText('POINT(6.7429 7.8023)')),
    ('Federal University Lokoja (Adankolo)', 'Adankolo', 'Lokoja', ST_GeogFromText('POINT(6.7290 7.8370)')),
    ('Ganaja Junction', 'Ganaja', 'Lokoja', ST_GeogFromText('POINT(6.7230 7.7820)')),
    ('Kogi State Secretariat', 'Phase 1', 'Lokoja', ST_GeogFromText('POINT(6.7450 7.8140)')),
    ('Natako Roundabout', 'Natako', 'Lokoja', ST_GeogFromText('POINT(6.7520 7.8060)')),
    ('Felele Motor Park', 'Felele', 'Lokoja', ST_GeogFromText('POINT(6.7060 7.7550)'));
