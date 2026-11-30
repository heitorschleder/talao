-- Sample data for the local sandbox. Not a real company.
INSERT INTO issuers (id, cnpj, legal_name, state_registration, uf, regime)
VALUES ('00000000-0000-0000-0000-00000000a001', '11222333000181', 'Oficina Exemplo Ltda (sample data)',
        '110042490114', 'SP', 'LUCRO_REAL')
ON CONFLICT DO NOTHING;
