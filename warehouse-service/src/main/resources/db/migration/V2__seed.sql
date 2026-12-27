INSERT INTO warehouses (id, code, name, address) VALUES
 (1,'WH-NORTH','North Distribution Center','100 North Ave'),
 (2,'WH-SOUTH','South Fulfillment Hub','200 South Rd')
ON CONFLICT (code) DO NOTHING;
SELECT setval('warehouses_id_seq', (SELECT max(id) FROM warehouses));

INSERT INTO storage_locations (id, warehouse_id, code, name, capacity_units) VALUES
 (1,1,'A-01','Zone A Rack 01',100),
 (2,1,'A-02','Zone A Rack 02',200),
 (3,2,'B-01','Zone B Rack 01',50),
 (4,2,'B-02','Zone B Rack 02',500)
ON CONFLICT (warehouse_id, code) DO NOTHING;
SELECT setval('storage_locations_id_seq', (SELECT max(id) FROM storage_locations));
