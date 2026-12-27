INSERT INTO categories (id, code, name) VALUES
 (1,'ELECTRONICS','Electronics'),
 (2,'FURNITURE','Furniture'),
 (3,'OFFICE','Office Supplies'),
 (4,'PACKAGING','Packaging')
ON CONFLICT (code) DO NOTHING;
SELECT setval('categories_id_seq', (SELECT max(id) FROM categories));

INSERT INTO products (id, sku, name, category_id, unit, unit_price) VALUES
 (1,'SKU-LAPTOP-01','Business Laptop 14in',1,'pcs',950.00),
 (2,'SKU-MONITOR-02','24in LED Monitor',1,'pcs',180.00),
 (3,'SKU-CHAIR-03','Ergonomic Office Chair',2,'pcs',220.00),
 (4,'SKU-DESK-04','Standing Desk 120cm',2,'pcs',340.00),
 (5,'SKU-NOTEBOOK-05','A4 Notebook Pack',3,'pack',12.50),
 (6,'SKU-BOX-06','Corrugated Shipping Box',4,'pcs',3.20)
ON CONFLICT (sku) DO NOTHING;
SELECT setval('products_id_seq', (SELECT max(id) FROM products));
