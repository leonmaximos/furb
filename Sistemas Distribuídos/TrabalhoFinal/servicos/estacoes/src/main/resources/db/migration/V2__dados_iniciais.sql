-- Dados iniciais (estações e carregadores fictícios). Os IDs são fixos para os scripts de teste.

-- Estação 1: capacidade (150 kW) MENOR que a soma nominal dos carregadores (224 kW).
-- O terceiro carregador DC só recebe a potência que sobrou: distribuição de potência demonstrável.
INSERT INTO estacao (id, nome, cidade, capacidade_kw) VALUES
    (1, 'Eletroposto Centro', 'Blumenau', 150.00),
    (2, 'Eletroposto Campus FURB', 'Blumenau', 60.00),
    (3, 'Estação de Teste de Carga', 'Blumenau', 220.00);

INSERT INTO carregador (id, estacao_id, codigo, tipo_conector, potencia_maxima_kw, preco_kwh, status) VALUES
    (101, 1, 'CEN-DC-01', 'CCS2', 60.00, 2.20, 'DISPONIVEL'),
    (102, 1, 'CEN-DC-02', 'CCS2', 60.00, 2.20, 'DISPONIVEL'),
    (103, 1, 'CEN-DC-03', 'CCS2', 60.00, 2.20, 'DISPONIVEL'),
    (104, 1, 'CEN-AC-01', 'TIPO2', 22.00, 1.60, 'DISPONIVEL'),
    (105, 1, 'CEN-AC-02', 'TIPO2', 22.00, 1.60, 'DISPONIVEL'),

    (201, 2, 'FURB-DC-01', 'CHADEMO', 50.00, 2.10, 'DISPONIVEL'),
    (202, 2, 'FURB-AC-01', 'TIPO2', 22.00, 1.50, 'DISPONIVEL'),
    (203, 2, 'FURB-AC-02', 'TIPO2', 22.00, 1.50, 'MANUTENCAO'),

    -- Estação 3: exatamente 10 unidades do recurso escasso (cenário F5).
    (301, 3, 'TST-AC-01', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (302, 3, 'TST-AC-02', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (303, 3, 'TST-AC-03', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (304, 3, 'TST-AC-04', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (305, 3, 'TST-AC-05', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (306, 3, 'TST-AC-06', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (307, 3, 'TST-AC-07', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (308, 3, 'TST-AC-08', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (309, 3, 'TST-AC-09', 'TIPO2', 22.00, 1.80, 'DISPONIVEL'),
    (310, 3, 'TST-AC-10', 'TIPO2', 22.00, 1.80, 'DISPONIVEL');
