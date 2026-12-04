package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Product;
import io.github.liperasz.acemotors.repository.product.ProductRepositoryQuery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

// Estende também ProductRepositoryQuery, que tem a pesquisa com filtro (implementada em ProductRepositoryImpl)
public interface ProductRepository extends JpaRepository<Product, Long>, ProductRepositoryQuery {

    // Baixa de estoque numa única instrução, só se houver unidades suficientes.
    // Devolve 0 quando outro pedido levou as últimas unidades
    @Modifying
    @Query("""
            update Product p set p.stockQuantity = p.stockQuantity - :quantity
            where p.id = :id and p.stockQuantity is not null and p.stockQuantity >= :quantity""")
    int decreaseStock(Long id, int quantity);

    @Modifying
    @Query("""
            update Product p set p.stockQuantity = p.stockQuantity + :quantity
            where p.id = :id and p.stockQuantity is not null""")
    int increaseStock(Long id, int quantity);

    // Trava o produto até o fim da transação: dois envios de imagem ao mesmo tempo não pegam a mesma posição
    // nem passam juntos do limite da galeria
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findByIdForUpdate(Long id);

    @Query("select p.stockQuantity from Product p where p.id = :id")
    Integer findStockQuantity(Long id);
}
