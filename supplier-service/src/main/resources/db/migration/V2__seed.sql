INSERT INTO suppliers (id, code, name, contact_name, email, phone) VALUES
 (1,'SUP-ACME','Acme Industrial Supply','Alice Tran','alice@acme.example','+1-555-0101'),
 (2,'SUP-GLOBAL','Global Components Ltd','Bob Lee','bob@global.example','+1-555-0102'),
 (3,'SUP-OFFICE','Office Depot Wholesale','Carol Kim','carol@office.example','+1-555-0103')
ON CONFLICT (code) DO NOTHING;
SELECT setval('suppliers_id_seq', (SELECT max(id) FROM suppliers));
