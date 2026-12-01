package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Administrator;
import io.github.liperasz.acemotors.enums.AdministratorStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdministratorRepository extends JpaRepository<Administrator, Long> {

    // Outros super administradores ativos: o sistema nunca fica sem nenhum
    long countBySuperAdminTrueAndStatusAndIdNot(AdministratorStatus status, Long id);
}
