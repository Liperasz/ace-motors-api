package io.github.liperasz.acemotors.entity;

import io.github.liperasz.acemotors.enums.PermissionProfile;
import jakarta.persistence.*;

// Permissão de acesso (ex: ROLE_REGISTER_PRODUCT), checada nos controllers com @PreAuthorize
@Entity
public class Permission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PermissionProfile profile;

    public Permission () {

    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public PermissionProfile getProfile() {
        return profile;
    }

    public void setProfile(PermissionProfile profile) {
        this.profile = profile;
    }
}
