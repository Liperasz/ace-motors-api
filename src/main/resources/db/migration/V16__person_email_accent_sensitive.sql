-- E-mail único sem diferenciar maiúsculas, mas diferenciando acentos: joao@ e joão@ são caixas postais
-- diferentes (com a collation padrão, utf8mb4_0900_ai_ci, um login com "joao@" entraria na conta de "joão@")
ALTER TABLE person MODIFY email VARCHAR(255) NOT NULL COLLATE utf8mb4_0900_as_ci;
