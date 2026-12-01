package io.github.liperasz.acemotors.audit.derived;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Produto em várias categorias (N:N) e pedido com vários itens: cada relatório conta cada coisa uma vez
class SalesReportCategoryTest extends DerivedReadTestSupport {

    @Test
    @DisplayName("Relatórios: produto em duas categorias conta inteiro em cada uma")
    void shouldCountProductInEachOfItsCategories() {
        String admin = adminToken();
        long categoryA = newCategory(admin);
        long categoryB = newCategory(admin);
        long productId = newProduct(admin, "1200.00", categoryA, categoryB);
        paidOrder(newBuyer("duas-categorias"), productId, 2);

        LocalDate today = LocalDate.now();
        for (long categoryId : new long[]{categoryA, categoryB}) {
            List<JsonNode> rows = categoryRows(admin, today, today, categoryId);
            assertThat(sum(rows, "quantity")).as("unidades na categoria %d", categoryId).isEqualByComparingTo("2");
            assertThat(sum(rows, "total")).as("valor na categoria %d", categoryId).isEqualByComparingTo("2400.00");
        }
    }

    @Test
    @DisplayName("Relatórios: produto em três categorias não é multiplicado nos relatórios por dia e por produto")
    void shouldNotMultiplySale_byNumberOfCategories() {
        String admin = adminToken();
        long productId = newProduct(admin, "300.00", newCategory(admin), newCategory(admin), newCategory(admin));
        long orderId = paidOrder(newBuyer("tres-categorias"), productId, 2);
        LocalDate day = LocalDate.of(2013, 2, 7);
        setSoldAt(orderId, noonUtc(day));

        List<JsonNode> days = dayRows(admin, day, day, day);
        assertThat(sum(days, "orders")).as("pedidos no dia").isEqualByComparingTo("1");
        assertThat(sum(days, "total")).as("total do dia").isEqualByComparingTo("600.00");
        List<JsonNode> products = productRows(admin, day, day, productId);
        assertThat(sum(products, "quantity")).as("unidades do produto").isEqualByComparingTo("2");
        assertThat(sum(products, "total")).as("valor do produto").isEqualByComparingTo("600.00");
    }

    @Test
    @DisplayName("Relatórios: pedido com vários itens conta como um pedido no dia; a categoria soma os itens")
    void shouldCountOrderOnce_whenItHasSeveralItems() {
        String admin = adminToken();
        long category = newCategory(admin);
        long productA = newProduct(admin, "100.00", category);
        long productB = newProduct(admin, "250.00", category);
        Buyer buyer = newBuyer("varios-itens");
        addToCart(buyer, productA, 1);
        addToCart(buyer, productB, 2);
        long orderId = checkout(buyer, null);
        pay(buyer, orderId);
        LocalDate day = LocalDate.of(2013, 2, 8);
        setSoldAt(orderId, noonUtc(day));

        List<JsonNode> days = dayRows(admin, day, day, day);
        assertThat(sum(days, "orders")).as("pedidos no dia").isEqualByComparingTo("1");
        assertThat(sum(days, "total")).as("total do dia").isEqualByComparingTo("600.00");
        List<JsonNode> categories = categoryRows(admin, day, day, category);
        assertThat(sum(categories, "quantity")).as("unidades na categoria").isEqualByComparingTo("3");
        assertThat(sum(categories, "total")).as("valor na categoria").isEqualByComparingTo("600.00");
    }
}
