package io.github.liperasz.acemotors.audit.money;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Invariantes de dinheiro do pedido como propriedades: cada caso combina de 1 a 3 produtos (preço e
// quantidade sorteados, com peso nas fronteiras: 1 centavo, centavos ímpares, quantidade 1 e 99) e um
// cupom de um dos 7 estratos (nenhum; percentual 0,01, 100 ou sorteado; fixo abaixo, igual ou acima do
// subtotal). Os casos saem de uma semente fixa, então se repetem a cada execução; o nome do caso mostra
// os valores. Outra semente ou mais casos: -Daudit.money.seed=<n> -Daudit.money.cases=<n>
class OrderMoneyPropertyTest extends MoneyTestSupport {

    private static final long SEED = Long.getLong("audit.money.seed", 20261201L);

    private static final int STRATA = 7;

    // 3 casos por estrato
    private static final int CASES = Integer.getInteger("audit.money.cases", 3 * STRATA);

    // Preço até 9.999.999,99: com 3 linhas de 99 unidades o pedido ainda cabe em DECIMAL(12,2)
    // (o estouro da coluna é testado à parte, R-09)
    private static final long MAX_PRICE_CENTS = 999_999_999L;

    record GeneratedLine(BigDecimal price, int quantity) {

        @Override
        public String toString() {
            return price.toPlainString() + "×" + quantity;
        }
    }

    record MoneyCase(int index, List<GeneratedLine> lines, String couponType, BigDecimal couponValue) {

        BigDecimal expectedSubtotal() {
            return lines.stream().map(line -> MoneyOracle.itemSubtotal(line.price(), line.quantity()))
                    .reduce(new BigDecimal("0.00"), BigDecimal::add);
        }

        @Override
        public String toString() {
            String coupon = couponType == null ? "sem cupom" : couponType + " " + couponValue.toPlainString();
            return "#" + index + " " + lines + " " + coupon;
        }
    }

    static Stream<MoneyCase> cases() {
        Random random = new Random(SEED);
        return IntStream.range(0, CASES).mapToObj(index -> generate(index, random));
    }

    static Stream<MoneyCase> couponCases() {
        return cases().filter(moneyCase -> moneyCase.couponType() != null);
    }

    private static MoneyCase generate(int index, Random random) {
        List<GeneratedLine> lines = new ArrayList<>();
        int size = 1 + random.nextInt(3);
        for (int i = 0; i < size; i++) {
            lines.add(new GeneratedLine(price(random), quantity(random)));
        }
        BigDecimal subtotal = new MoneyCase(index, lines, null, null).expectedSubtotal();
        long subtotalCents = subtotal.movePointRight(2).longValueExact();
        // O tipo de cupom vem do índice (estratos), para toda execução passar por todas as fronteiras;
        // os valores dentro de cada estrato são sorteados
        return switch (index % STRATA) {
            case 0 -> new MoneyCase(index, lines, null, null);
            case 1 -> new MoneyCase(index, lines, "PERCENTAGE", money("0.01"));
            case 2 -> new MoneyCase(index, lines, "PERCENTAGE", money("100.00"));
            case 3 -> new MoneyCase(index, lines, "PERCENTAGE", BigDecimal.valueOf(1 + random.nextInt(10_000), 2));
            case 4 -> new MoneyCase(index, lines, "FIXED_VALUE",
                    BigDecimal.valueOf(Math.max(1, (long) (random.nextDouble() * subtotalCents)), 2));
            case 5 -> new MoneyCase(index, lines, "FIXED_VALUE", subtotal);
            default -> new MoneyCase(index, lines, "FIXED_VALUE",
                    BigDecimal.valueOf(subtotalCents + 1 + (long) (random.nextDouble() * subtotalCents), 2));
        };
    }

    // Preço com número de dígitos sorteado (de centavos a milhões), para não ficar só nos valores grandes
    private static BigDecimal price(Random random) {
        if (random.nextInt(8) == 0) {
            return money("0.01");
        }
        long limit = Math.min(MAX_PRICE_CENTS, (long) Math.pow(10, 1 + random.nextInt(9)));
        long cents = 1 + (long) (random.nextDouble() * limit);
        // Metade dos preços termina em centavo ímpar
        if (random.nextBoolean() && cents % 2 == 0) {
            cents = cents == MAX_PRICE_CENTS ? cents - 1 : cents + 1;
        }
        return BigDecimal.valueOf(Math.min(cents, MAX_PRICE_CENTS), 2);
    }

    private static int quantity(Random random) {
        return switch (random.nextInt(4)) {
            case 0 -> 1;
            case 1 -> 99;
            default -> 1 + random.nextInt(99);
        };
    }

    // Monta o caso pela API: produtos, carrinho, cupom e checkout
    private record Placed(Buyer buyer, long orderId, List<Line> lines) {

    }

    private Placed place(MoneyCase moneyCase) {
        String admin = adminToken();
        Buyer buyer = newBuyer("money-" + moneyCase.index());
        List<Line> lines = new ArrayList<>();
        for (GeneratedLine generated : moneyCase.lines()) {
            long productId = newProduct(admin, generated.price());
            addToCart(buyer, productId, generated.quantity());
            lines.add(new Line(productId, generated.price(), generated.quantity()));
        }
        String code = moneyCase.couponType() == null ? null
                : newCoupon(admin, moneyCase.couponType(), moneyCase.couponValue());
        return new Placed(buyer, checkoutOk(buyer, code), lines);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @DisplayName("I-02: cada item vale preço × quantidade e a soma dos itens é o subtotal")
    void itemsAddUpToSubtotal(MoneyCase moneyCase) {
        Placed placed = place(moneyCase);

        List<Map<String, Object>> items = orderItems(placed.orderId());
        assertThat(items).as("um item por linha do carrinho").hasSize(placed.lines().size());
        BigDecimal sum = new BigDecimal("0.00");
        for (Line line : placed.lines()) {
            Map<String, Object> item = items.stream()
                    .filter(row -> ((Number) row.get("product_id")).longValue() == line.productId())
                    .findFirst().orElseThrow();
            assertThat(((Number) item.get("quantity")).intValue()).isEqualTo(line.quantity());
            assertThat((BigDecimal) item.get("unit_price")).as("preço do item = preço do produto")
                    .isEqualByComparingTo(line.price());
            assertThat((BigDecimal) item.get("subtotal")).as("subtotal do item %s", line)
                    .isEqualByComparingTo(MoneyOracle.itemSubtotal(line.price(), line.quantity()));
            sum = sum.add((BigDecimal) item.get("subtotal"));
        }
        assertThat(orderValues(placed.orderId()).subtotal()).as("subtotal do pedido = soma dos itens")
                .isEqualByComparingTo(sum)
                .isEqualByComparingTo(moneyCase.expectedSubtotal());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @DisplayName("I-01: 0 ≤ desconto ≤ subtotal, total = subtotal − desconto, tudo em centavos")
    void totalIsSubtotalMinusBoundedDiscount(MoneyCase moneyCase) {
        Placed placed = place(moneyCase);

        OrderValues values = orderValues(placed.orderId());
        assertThat(values.discount()).as("desconto não negativo").isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(values.discount()).as("desconto não passa do subtotal").isLessThanOrEqualTo(values.subtotal());
        assertThat(values.total()).as("total = subtotal − desconto")
                .isEqualByComparingTo(values.subtotal().subtract(values.discount()));
        // Arredondamento: seja qual for o modo, o desconto fica a no máximo meio centavo do valor exato
        BigDecimal exact = MoneyOracle.exactDiscount(moneyCase.couponType(), moneyCase.couponValue(),
                values.subtotal());
        assertThat(values.discount().subtract(exact).abs()).as("desconto a até meio centavo do exato (%s)", exact)
                .isLessThanOrEqualTo(money("0.005"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @DisplayName("R-26: desconto percentual arredondado HALF_UP em centavos; fixo limitado ao subtotal")
    void discountFollowsCouponRule(MoneyCase moneyCase) {
        Placed placed = place(moneyCase);

        assertThat(orderValues(placed.orderId()).discount())
                .isEqualByComparingTo(MoneyOracle.discount(moneyCase.couponType(), moneyCase.couponValue(),
                        moneyCase.expectedSubtotal()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @DisplayName("I-06: o retrato e o pagamento aprovado valem exatamente o total do pedido")
    void chargedAmountEqualsOrderTotal(MoneyCase moneyCase) {
        Placed placed = place(moneyCase);
        OrderValues values = orderValues(placed.orderId());

        assertThat(snapshotTotal(placed.orderId())).as("total do retrato").isEqualByComparingTo(values.total());
        if (values.total().signum() == 0) {
            // Total zero: o pedido já nasce pago e não há o que cobrar
            assertThat(values.status()).isEqualTo("PAID");
            assertThat(payments(placed.orderId())).as("nenhum pagamento de pedido gratuito").isEmpty();
            return;
        }
        Response payment = expectStatus(payByCard(placed.buyer(), placed.orderId()), 201, "pagamento");
        assertThat(payment.json().get("status").asString()).isEqualTo("APPROVED");
        List<Map<String, Object>> stored = payments(placed.orderId());
        assertThat(stored).hasSize(1);
        assertThat((BigDecimal) stored.get(0).get("amount")).as("valor cobrado = total do pedido")
                .isEqualByComparingTo(values.total());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("couponCases")
    @DisplayName("Cupom: a simulação (GET /me/coupons/validate) dá o mesmo desconto e total que o checkout")
    void couponSimulationMatchesCheckout(MoneyCase moneyCase) {
        Placed placed = place(moneyCase);
        OrderValues values = orderValues(placed.orderId());
        String code = jdbc.queryForObject(
                "SELECT c.code FROM coupon c JOIN orders o ON o.coupon_id = c.id WHERE o.id = ?",
                String.class, placed.orderId());

        Response simulation = expectStatus(call(HttpMethod.GET, "/me/coupons/validate?code=" + code
                + "&subtotal=" + values.subtotal().toPlainString(), placed.buyer().token(), null), 200, "simulação");

        assertThat(simulation.json().get("discount").decimalValue()).as("desconto simulado")
                .isEqualByComparingTo(values.discount());
        assertThat(simulation.json().get("total").decimalValue()).as("total simulado")
                .isEqualByComparingTo(values.total());
    }
}
