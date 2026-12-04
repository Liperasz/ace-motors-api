# Regras oficiais da auditoria

Data: 2026-11-30. Origem: respostas do dono do produto às perguntas P1–P18 de `achados-requisitos.md`.

- **Decididas pelo dono:** P2 (prazo de pagamento de **1 hora, sem outros limites**) e P9 (arrependimento, devolução e extravio **entram no escopo**).
- **Aprovadas como recomendadas:** todas as demais.
- Os detalhes marcados com **[decisão do agente]** não estavam na pergunta; foram preenchidos para a regra poder ser testada e podem ser corrigidos.

Cada regra é a fonte do oráculo dos testes da Fase 4: o teste cita o `R-xx` no `@DisplayName`.

## Administradores (A-01)

**R-01 · Desativação de administrador**
- O administrador tem status `ACTIVE` ou `DISABLED`. A desativação substitui a exclusão física (o histórico continua apontando para ele).
- Desativar encerra todas as sessões dele (refresh tokens revogados).
- Administrador `DISABLED`: login recusado, renovação recusada e nenhuma ação registrada em nome dele (`findForAction` → 400).
- [decisão do agente] O access token que já existia vale até expirar (no máximo 15 min), como no bloqueio de cliente.

**R-02 · Super administrador**
- Só um super administrador cria, edita, desativa ou reativa administradores. Um administrador comum que tentar → 403.
- Ninguém desativa a si mesmo (400).
- [decisão do agente] O sistema sempre mantém pelo menos um super administrador ativo: desativar o último → 400.

## Pedido e pagamento

**R-03 · Prazo de pagamento (A-02, P2)**
- O pedido `AWAITING_PAYMENT` tem **1 hora** para ser pago, contada do checkout (prazo configurável por variável de ambiente).
- Vencido o prazo, uma tarefa agendada cancela o pedido pela mesma rotina de cancelamento: devolve o uso do cupom e recusa o PIX pendente. O histórico registra a mudança sem administrador, com a observação do vencimento.
- Pagamento ou confirmação de PIX depois do prazo é recusado (400) **mesmo que a tarefa ainda não tenha rodado**.
- **Sem** limite de pedidos pendentes por cliente e **sem** limite de usos de cupom por cliente (decisão do dono).

**R-04 · Confirmação do PIX (A-03)**
- O cliente não confirma o próprio PIX: a rota do cliente deixa de existir ou devolve 403.
- A confirmação vem de um endpoint que simula o banco, protegido por um segredo próprio (variável de ambiente), ou de um administrador.
- O cliente continua podendo consultar e cancelar o próprio PIX pendente.

**R-05 · Concorrência e cobrança única (A-04)**
- Um pedido tem no máximo **um** pagamento `APPROVED` e no máximo **um** `PENDING`, mesmo com requisições simultâneas.
- `0 ≤ currentUsage ≤ maxUsage` em qualquer ordem de checkouts e cancelamentos simultâneos, e `currentUsage` é igual ao número de pedidos não cancelados com o cupom.
- Pedido `CANCELLED` nunca fica com pagamento `APPROVED` ou `PENDING`.
- A requisição que perde a disputa recebe 409 e não deixa nenhum efeito parcial.
- A proteção é explícita no código (versão ou incremento numa única instrução no banco), sem depender de deadlock do motor.

**R-06 · Estoque opcional (A-05)**
- O produto tem quantidade opcional; nula = sem controle (comportamento atual).
- [decisão do agente] O checkout recusa quantidade maior que o estoque (400). A baixa acontece no pagamento aprovado (ou no checkout de total zero). Se, na hora de pagar, o estoque não for mais suficiente → 409 `product.out-of-stock`, nenhuma cobrança.
- Estoque zerado leva o produto a `OUT_OF_STOCK` automaticamente, com histórico sem administrador.
- O cancelamento ou devolução de um pedido pago devolve a quantidade ao estoque.

**R-07 · Preço conferido no checkout (A-10)**
- O `CheckoutRequest` aceita `expectedTotal` opcional. Se for diferente do total calculado → 409 `order.price-changed` com o total novo na mensagem, e nada é gravado (pedido, cupom, carrinho).
- Sem `expectedTotal`, o checkout segue como hoje.

**R-08 · Arrependimento, devolução e extravio (A-09, P9)**
- O cliente pede a devolução de um pedido `DELIVERED` até **7 dias** depois da entrega → `RETURN_REQUESTED`. Depois de 7 dias → 400.
- O administrador aprova (`RETURNED`, com estorno do pagamento aprovado e devolução do estoque) ou recusa (volta a `DELIVERED`, com observação obrigatória). [decisão do agente: a recusa volta a `DELIVERED`]
- [decisão do agente] O cupom usado **não** é devolvido na devolução (o benefício já foi consumido).
- O administrador pode cancelar um pedido `SHIPPED` (extravio ou recusa na entrega), com estorno.
- Todas essas transições geram histórico; a tabela de transições do pedido é atualizada no `CLAUDE.md` e no Swagger.

**R-09 · Teto do valor do pedido (A-16)**
- O checkout recusa com mensagem própria (400) um subtotal que não cabe na coluna `DECIMAL(12,2)`, em vez do erro genérico.

**R-10 · Pagamento simulado documentado (A-17)**
- Continua a simulação atual (cartão salvo aprova; cartão digitado só pelo algoritmo de Luhn), descrita no Swagger e no README como simulação.

## Contas, acesso e dados pessoais

**R-11 · Troca de e-mail (A-07)**
- Mudar o e-mail em `PUT /me` exige `currentPassword` (senha errada → 400, nada muda).
- O e-mail antigo recebe um aviso da troca.
- A troca encerra todas as sessões, como a troca de senha.
- Mudar só o nome não exige a senha.

**R-12 · Exclusão de conta respeitada (A-08)**
- O administrador não muda o status de uma conta `INACTIVE` (400).
- [decisão do agente] Conta `BLOCKED` é anonimizada depois de um prazo de retenção configurável (padrão sugerido: 180 dias desde o bloqueio), salvo pedido pago ou enviado em andamento.

**R-13 · Avaliação pública sem identificar o comprador (A-06)**
- Nas rotas públicas, o autor aparece como primeiro nome + inicial do sobrenome ("Ana S.") e sem `clientId`.
- O administrador vê o nome completo.

**R-14 · Moderação (A-15)**
- A remoção pelo administrador é lógica: guarda quem removeu, quando e o motivo (obrigatório).
- A avaliação removida não aparece publicamente, não entra na média nem na contagem, e o item continua contando como "já avaliado" (nova avaliação → 409).

**R-15 · Cadastro revela e-mail existente (A-14)**
- Aceito: `POST /auth/register` continua respondendo 409 para e-mail em uso. Fica documentado no README.

**R-16 · Anonimização completa (A-19)**
- A anonimização apaga o comentário das avaliações do cliente (a nota fica).
- Nenhum log grava e-mail.
- O README documenta que o endereço em texto do pedido fica guardado por obrigação fiscal.

## Autenticação

**R-17 · Limite de tentativas de login (A-11)**
- Limite por e-mail, de qualquer IP, com espera crescente (não um bloqueio duro de 15 min que um terceiro dispare).
- Limite por IP, para qualquer e-mail.
- Limite simples na validação de cupom (`GET /me/coupons/validate`).
- A documentação de entrega exige `FORWARD_HEADERS_STRATEGY=native`, com o Nginx sobrescrevendo `X-Forwarded-For`.

**R-18 · Recuperação de senha em produção (A-13)**
- Fora do ambiente de desenvolvimento, com o e-mail desligado, a recuperação de senha é recusada e o link nunca vai para o log.

**R-19 · Renovação em várias abas (A-20)**
- Um refresh token trocado há no máximo ~10 s ainda é aceito sem disparar a detecção de reuso (todas as sessões só caem fora dessa tolerância).

## Catálogo, relatórios e ambiente

**R-20 · Visibilidade do catálogo (A-18)**
- Para quem não é administrador, produto `INACTIVE` não aparece na listagem e o detalhe responde 404. `OUT_OF_STOCK` continua visível.

**R-21 · Data da venda nos relatórios (A-12)**
- A venda conta na data em que o pagamento foi aprovado (ou do checkout de total zero).
- O estorno aparece como valor negativo na data do estorno; o período original não muda.

**R-22 · Período máximo de relatório (A-24)**
- Período maior que 366 dias → 400. O agrupamento por dia é feito no banco.

**R-23 · Arquivos de imagem (A-21)**
- A imagem antiga só é apagada depois do commit; se a transação falhar, o produto continua com uma imagem que existe.

**R-24 · Fuso horário (A-22)**
- Os instantes são gravados em UTC no banco, independentemente do fuso da JVM.
- O "dia" de negócio (cupons, filtros e relatórios) usa um fuso configurado (`America/Sao_Paulo`), não o fuso do sistema.

**R-25 · Testes isolados (A-23)**
- Os testes rodam num MySQL 8.4 descartável, nunca no banco do `docker compose`, e com a tarefa de anonimização desligada.

## Dinheiro

**R-26 · Arredondamento do desconto (família C, confirmada em 2026-12-01)**
- O desconto percentual é `subtotal × percentual / 100`, arredondado para centavos com **HALF_UP** (meio centavo sobe: 0,005 → 0,01).
- O total é sempre `subtotal − desconto`, os dois já em centavos; a simulação do cupom usa o mesmo cálculo.
