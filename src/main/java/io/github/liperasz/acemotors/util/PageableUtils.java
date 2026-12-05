package io.github.liperasz.acemotors.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

// Ajustes no Pageable que chega dos controllers
public class PageableUtils {

    private PageableUtils () {

    }

    // Mantém página e tamanho e descarta o sort. Serve para consultas com a ordem no nome do método
    // (ex.: OrderByUpdateTimeDescIdDesc), que já é total: o sort do pedido e o desempate do StablePageableResolver
    // só seriam acrescentados depois dela, sem efeito, e um campo inexistente quebraria a consulta
    public static Pageable fixedOrder(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
    }
}
