package io.github.liperasz.acemotors.repository;

import io.github.liperasz.acemotors.entity.Permission;
import io.github.liperasz.acemotors.enums.PermissionProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PermissionRepository extends JpaRepository<Permission, Long> {

    // Permissões padrão de quem acabou de se cadastrar
    List<Permission> findByProfile(PermissionProfile profile);
}
