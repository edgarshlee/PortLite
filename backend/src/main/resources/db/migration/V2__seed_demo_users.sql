-- 데모 계정. 비밀번호는 모두 portlite1! (BCrypt)
-- shortcut: 데모 전용 계정이 모든 환경에 생성됨, 실제 운영 배포 시 시드를 프로파일별 location으로 분리
INSERT INTO users (email, password_hash, role, company_name) VALUES
    ('shipper1@portlite.dev', '$2a$10$t.wZS2A/wQJlBPt0khWlD.pYYV6oi1InSJzOVOGhVeDHoWlsWAoZy', 'SHIPPER', '한빛무역'),
    ('shipper2@portlite.dev', '$2a$10$t.wZS2A/wQJlBPt0khWlD.pYYV6oi1InSJzOVOGhVeDHoWlsWAoZy', 'SHIPPER', '새솔전자'),
    ('operator@portlite.dev', '$2a$10$t.wZS2A/wQJlBPt0khWlD.pYYV6oi1InSJzOVOGhVeDHoWlsWAoZy', 'OPERATOR', 'PortLite 포워딩');
