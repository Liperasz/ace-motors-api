package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Coupon;
import io.github.liperasz.acemotors.repository.coupon.CouponRepositoryQuery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long>, CouponRepositoryQuery {

    Optional<Coupon> findByCode(String code);

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, Long id);

    // Conta um uso numa única instrução, só se ainda houver usos sobrando.
    // Devolve 0 quando outro pedido levou o último uso
    @Modifying
    @Query("update Coupon c set c.currentUsage = c.currentUsage + 1 where c.id = :id and c.currentUsage < c.maxUsage")
    int incrementUsage(Long id);

    @Modifying
    @Query("update Coupon c set c.currentUsage = c.currentUsage - 1 where c.id = :id and c.currentUsage > 0")
    int decrementUsage(Long id);
}
