-- 데모 시연용 발주. 테스트는 이 시드에 의존하지 않는다.
-- shortcut: 데모 전용 데이터가 모든 환경에 생성됨, 운영 배포 시 V2 시드와 함께 프로파일별 location으로 분리
INSERT INTO purchase_order (po_number, shipper_id, supplier_name, status, cargo_ready_date, created_at)
SELECT 'PO-2026-0001', id, 'Shenzhen Bright Electronics', 'CARGO_READY', DATE '2026-12-05', now()
FROM users WHERE email = 'shipper1@portlite.dev';
INSERT INTO purchase_order (po_number, shipper_id, supplier_name, status, created_at)
SELECT 'PO-2026-0002', id, 'Ningbo Home Goods', 'OPEN', now()
FROM users WHERE email = 'shipper1@portlite.dev';

INSERT INTO po_line (po_id, line_no, sku, description, quantity)
SELECT po.id, line.line_no, line.sku, line.description, line.quantity
FROM purchase_order po
JOIN (VALUES
    ('PO-2026-0001', 1, 'LED-40W', 'LED 패널 40W', 100),
    ('PO-2026-0001', 2, 'DRV-01', 'LED 드라이버', 300),
    ('PO-2026-0002', 1, 'MUG-350', '머그컵 350ml', 500),
    ('PO-2026-0002', 2, 'PLT-26', '접시 26cm', 400),
    ('PO-2026-0002', 3, 'BWL-15', '볼 15cm', 600)
) AS line (po_number, line_no, sku, description, quantity) ON line.po_number = po.po_number
JOIN users u ON u.id = po.shipper_id AND u.email = 'shipper1@portlite.dev';
