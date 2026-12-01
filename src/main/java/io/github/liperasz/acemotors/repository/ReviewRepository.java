package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.dto.review.ProductRating;
import io.github.liperasz.acemotors.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReviewRepository extends JpaRepository<Review, Long> {

    // Avaliações visíveis de um produto (navegando review -> orderItem -> product); as removidas pela moderação não
    Page<Review> findByOrderItemProductIdAndRemovedAtIsNull(Long productId, Pageable pageable);

    Optional<Review> findByIdAndRemovedAtIsNull(Long id);

    boolean existsByOrderItemId(Long orderItemId);

    // Avaliação do próprio cliente (para editar ou excluir); a removida pela moderação não volta a ser editada
    Optional<Review> findByIdAndOrderItemOrderClientIdAndRemovedAtIsNull(Long id, Long clientId);

    // Média das notas de um produto (null se ainda não tem avaliação)
    @Query("select avg(r.rating) from Review r where r.orderItem.product.id = :productId and r.removedAt is null")
    Double averageRating(Long productId);

    // Média e quantidade de avaliações de vários produtos em uma consulta só
    // (produto sem avaliação não aparece no resultado)
    @Query("""
            select new io.github.liperasz.acemotors.dto.review.ProductRating(
                r.orderItem.product.id, avg(r.rating), count(r))
            from Review r
            where r.orderItem.product.id in :productIds and r.removedAt is null
            group by r.orderItem.product.id
            """)
    List<ProductRating> findRatings(Collection<Long> productIds);

    // Anonimização: o comentário (texto livre, pode identificar a pessoa) sai; a nota continua na média
    @Modifying
    @Query("""
            update Review r set r.comment = null
            where r.orderItem.id in (select i.id from OrderItem i where i.order.client.id = :clientId)""")
    int eraseCommentsByClientId(Long clientId);
}
