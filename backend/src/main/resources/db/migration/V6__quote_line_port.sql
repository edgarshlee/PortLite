-- 출발지·도착지 부대비용(THC 등)을 구분해 표시하기 위한 항구 코드. 항구 공통 비용과 해상운임은 null
ALTER TABLE quote_line ADD COLUMN port_code VARCHAR(5);
