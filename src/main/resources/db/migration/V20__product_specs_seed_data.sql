-- ---------------------------------------------------------------------
-- Dados de exemplo: ficha técnica e descrição longa dos produtos 1 a 14
-- e o modelo de especificações de cada tipo de veículo.
-- Os números ficam no topo do que existe hoje em cada segmento, sem nada futurista
-- ---------------------------------------------------------------------

INSERT INTO category_spec_template (category_id, position, label) VALUES
    (1, 0, 'Potência'), (1, 1, 'Torque'), (1, 2, '0-100 km/h'), (1, 3, 'Velocidade máxima'), (1, 4, 'Motorização'), (1, 5, 'Tração'),
    (5, 0, 'Potência'), (5, 1, '0-100 km/h'), (5, 2, 'Velocidade máxima'), (5, 3, 'Motor'), (5, 4, 'Peso'),
    (6, 0, 'Velocidade de cruzeiro'), (6, 1, 'Alcance'), (6, 2, 'Teto de serviço'), (6, 3, 'Passageiros'), (6, 4, 'Motorização'),
    (7, 0, 'Potência'), (7, 1, 'Velocidade máxima'), (7, 2, 'Autonomia'), (7, 3, 'Peso'), (7, 4, 'Recarga'),
    (8, 0, 'Alcance'), (8, 1, 'Velocidade máxima'), (8, 2, 'Teto de serviço'), (8, 3, 'Passageiros'), (8, 4, 'Pista de decolagem'),
    (9, 0, 'Comprimento'), (9, 1, 'Velocidade máxima'), (9, 2, 'Autonomia'), (9, 3, 'Motorização'), (9, 4, 'Hóspedes');

INSERT INTO product_spec (product_id, position, label, value) VALUES
    -- Ace Voltage R: hipercarro elétrico
    (1, 0, 'Potência', '2.150 cv'),
    (1, 1, 'Torque', '2.400 Nm'),
    (1, 2, '0-100 km/h', '1,7 s'),
    (1, 3, 'Velocidade máxima', '432 km/h'),
    (1, 4, 'Motorização', '4 motores elétricos, bateria de 120 kWh'),
    (1, 5, 'Autonomia', '550 km'),
    -- Ace Silverline E: sedã esportivo elétrico
    (2, 0, 'Potência', '1.250 cv'),
    (2, 1, 'Torque', '1.950 Nm'),
    (2, 2, '0-100 km/h', '2,0 s'),
    (2, 3, 'Velocidade máxima', '330 km/h'),
    (2, 4, 'Autonomia', '680 km'),
    (2, 5, 'Lugares', '5'),
    -- Ace Stormbreaker: superesportivo híbrido V12
    (3, 0, 'Potência combinada', '1.030 cv'),
    (3, 1, 'Torque', '960 Nm'),
    (3, 2, '0-100 km/h', '2,3 s'),
    (3, 3, 'Velocidade máxima', '350 km/h'),
    (3, 4, 'Motorização', 'V12 6.5 aspirado + 3 motores elétricos'),
    (3, 5, 'Autonomia elétrica', '15 km'),
    -- Ace Monarch V16: hipercarro híbrido V16
    (4, 0, 'Potência combinada', '1.800 cv'),
    (4, 1, 'Torque', '1.600 Nm'),
    (4, 2, '0-100 km/h', '2,0 s'),
    (4, 3, 'Velocidade máxima', '445 km/h'),
    (4, 4, 'Motorização', 'V16 8.3 aspirado + 3 motores elétricos'),
    (4, 5, 'Produção', '250 unidades'),
    -- Ace Apex RS: esportivo de pista aspirado
    (5, 0, 'Potência', '525 cv'),
    (5, 1, 'Torque', '465 Nm'),
    (5, 2, '0-100 km/h', '3,2 s'),
    (5, 3, 'Velocidade máxima', '296 km/h'),
    (5, 4, 'Motorização', '6 cilindros boxer 4.0 aspirado, 9.000 rpm'),
    (5, 5, 'Downforce', '860 kg a 285 km/h'),
    -- Ace Heritage V12: gran turismo V12
    (6, 0, 'Potência', '830 cv'),
    (6, 1, 'Torque', '692 Nm'),
    (6, 2, '0-100 km/h', '2,8 s'),
    (6, 3, 'Velocidade máxima', '340 km/h'),
    (6, 4, 'Motorização', 'V12 6.5 aspirado, 9.500 rpm'),
    (6, 5, 'Tração', 'Traseira'),
    -- Ace Whirlwind H6: helicóptero monomotor
    (7, 0, 'Velocidade de cruzeiro', '250 km/h'),
    (7, 1, 'Alcance', '650 km'),
    (7, 2, 'Teto de serviço', '7.000 m'),
    (7, 3, 'Passageiros', '6'),
    (7, 4, 'Motorização', '1 turbina de 950 shp'),
    -- Ace Zipline S: patinete elétrico
    (8, 0, 'Potência', '2 motores, 10.000 W de pico'),
    (8, 1, 'Velocidade máxima', '110 km/h'),
    (8, 2, 'Autonomia', '150 km'),
    (8, 3, 'Peso', '68 kg'),
    (8, 4, 'Recarga', '0 a 100% em 3 h'),
    -- Ace Razor V4: superbike
    (9, 0, 'Potência', '234 cv'),
    (9, 1, '0-100 km/h', '2,6 s'),
    (9, 2, 'Velocidade máxima', '305 km/h'),
    (9, 3, 'Motor', 'V4 de 1.103 cc'),
    (9, 4, 'Peso', '159 kg a seco'),
    -- Ace Altitude 300: jato executivo leve
    (10, 0, 'Alcance', '3.750 km'),
    (10, 1, 'Velocidade máxima', '860 km/h (Mach 0,80)'),
    (10, 2, 'Teto de serviço', '13.700 m'),
    (10, 3, 'Passageiros', '10'),
    (10, 4, 'Pista de decolagem', '980 m'),
    -- Ace Wavecrest E8: lancha elétrica com hidrofólios
    (11, 0, 'Comprimento', '8,5 m'),
    (11, 1, 'Velocidade máxima', '30 nós'),
    (11, 2, 'Autonomia', '57 milhas náuticas a 22 nós'),
    (11, 3, 'Motorização', 'Elétrica, bateria de 69 kWh'),
    (11, 4, 'Hóspedes', '8'),
    -- Ace Oceanic 80: iate com flybridge
    (12, 0, 'Comprimento', '24,4 m'),
    (12, 1, 'Velocidade máxima', '33 nós'),
    (12, 2, 'Autonomia', '300 milhas náuticas'),
    (12, 3, 'Motorização', '2 motores diesel de 1.900 hp'),
    (12, 4, 'Hóspedes', '8 em 4 suítes'),
    -- Ace Altitude 600: jato executivo de longo alcance
    (13, 0, 'Alcance', '15.000 km'),
    (13, 1, 'Velocidade máxima', '1.000 km/h (Mach 0,935)'),
    (13, 2, 'Teto de serviço', '15.500 m'),
    (13, 3, 'Passageiros', '19'),
    (13, 4, 'Pista de decolagem', '1.800 m'),
    -- Ace Razor E: moto elétrica esportiva
    (14, 0, 'Potência', '204 cv'),
    (14, 1, '0-100 km/h', '2,6 s'),
    (14, 2, 'Velocidade máxima', '270 km/h'),
    (14, 3, 'Autonomia', '300 km'),
    (14, 4, 'Peso', '225 kg');

UPDATE product SET long_description = CASE id
    WHEN 1 THEN 'O Ace Voltage R leva a tração elétrica ao limite: um motor para cada roda, vetorização de torque a cada milissegundo e uma bateria estrutural que também forma o chassi de fibra de carbono. Do silêncio da partida aos 432 km/h, cada número foi medido em pista, não em simulador.'
    WHEN 2 THEN 'O Ace Silverline E prova que um sedã de cinco lugares pode encarar hipercarros. A carroceria de alumínio esconde três motores e uma bateria de longa autonomia, e o interior em couro natural e madeira de reflorestamento transforma a viagem de 680 km em um passeio.'
    WHEN 3 THEN 'O Ace Stormbreaker une o último V12 aspirado da casa a três motores elétricos. O resultado é um superesportivo que sai da garagem em silêncio, no modo elétrico, e encontra o corte de giro do V12 a 9.250 rpm quando a estrada pede.'
    WHEN 4 THEN 'O Ace Monarch V16 é a peça mais exclusiva da coleção: 250 unidades numeradas, motor V16 aspirado desenvolvido do zero e uma caixa de câmbio de oito marchas. O painel de instrumentos é mecânico, feito por relojoeiros, porque algumas coisas não precisam de tela.'
    WHEN 5 THEN 'O Ace Apex RS nasceu na pista e foi homologado para a rua. O seis cilindros aspirado gira a 9.000 rpm, a aerodinâmica ativa gera 860 kg de downforce e cada quilo foi tirado do lugar certo. É o carro para quem mede o fim de semana em voltas.'
    WHEN 6 THEN 'O Ace Heritage V12 foi o último gran turismo da marca com motor V12 aspirado sem eletrificação. Saiu de linha, mas continua sendo a referência de som, de entrega linear de potência e de conforto em longas viagens.'
    WHEN 7 THEN 'O Ace Whirlwind H6 é o helicóptero monomotor para quem quer ir longe com conforto. A cabine para seis passageiros tem isolamento acústico de jato executivo, e a turbina de 950 shp garante desempenho em grandes altitudes, do litoral à cordilheira.'
    WHEN 8 THEN 'O Ace Zipline S é micromobilidade sem concessões: dois motores, suspensão ajustável nas duas rodas, freios hidráulicos e quadro de alumínio aeronáutico. Uma única carga cobre a semana inteira de deslocamentos pela cidade.'
    WHEN 9 THEN 'A Ace Razor V4 traz a tecnologia das corridas de superbike para a rua. O motor V4 de 1.103 cc, o quadro de alumínio e as asas aerodinâmicas mantêm a moto no chão a mais de 300 km/h, e a eletrônica ajusta tração e frenagem a cada curva.'
    WHEN 10 THEN 'O Ace Altitude 300 é o jato leve mais rápido da categoria. Opera em pistas curtas, leva até dez passageiros e cruza o país sem escalas, com uma cabine pressurizada que mantém a altitude de cabine de um voo comercial muito abaixo da real.'
    WHEN 11 THEN 'A Ace Wavecrest E8 decola sobre hidrofólios controlados por computador e navega acima da água, sem enjoo e sem esteira. Gasta uma fração da energia de uma lancha comum e não deixa barulho nem cheiro de combustível para trás.'
    WHEN 12 THEN 'O Ace Oceanic 80 é um iate de 80 pés para longas temporadas no mar. Quatro suítes com vista para o oceano, flybridge com bar e jacuzzi, garagem para um jet ski e cabines para a tripulação, com estabilizadores que mantêm a calma mesmo com mar agitado.'
    WHEN 13 THEN 'O Ace Altitude 600 liga São Paulo a Tóquio com uma escala ou a Nova York, Londres e Dubai sem nenhuma. A cabine de quatro ambientes tem suíte com cama de casal, chuveiro e a menor altitude de cabine da categoria, para chegar descansado do outro lado do mundo.'
    WHEN 14 THEN 'A Ace Razor E é a superbike elétrica para o dia a dia: aceleração instantânea, 300 km de autonomia e recarga rápida em 40 minutos. O chassi da Razor V4 e o painel conectado completam uma moto que não pede desculpas por ser elétrica.'
END
WHERE id BETWEEN 1 AND 14;
