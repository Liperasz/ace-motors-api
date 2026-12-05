package io.github.liperasz.acemotors.config;

import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

// Todo Pageable que chega a um controller passa por aqui. Paginar com LIMIT/OFFSET só é correto se o ORDER BY for
// total: com empate (ex.: duas categorias com o mesmo displayOrder) o MySQL pode devolver a mesma linha em duas
// páginas e pular outra. Por isso o id entra sempre como último critério:
// - sem "sort" (e sem @SortDefault no endpoint): ordena por id crescente;
// - com "sort": acrescenta o id no fim, na mesma direção do último critério (sort=createdAt,desc → id desc).
// Cuida da ordem só o que vem do controller; consultas com OrderBy no nome já terminam no id e recebem o Pageable
// sem sort (PageableUtils.fixedOrder)
public class StablePageableResolver implements HandlerMethodArgumentResolver {

    private static final String TIEBREAKER = "id";

    private final PageableHandlerMethodArgumentResolver delegate;

    public StablePageableResolver (PageableHandlerMethodArgumentResolver delegate) {
        this.delegate = delegate;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return delegate.supportsParameter(parameter);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Pageable pageable = delegate.resolveArgument(parameter, mavContainer, webRequest, binderFactory);

        if (pageable.isUnpaged()) {
            return pageable;
        }

        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), withTiebreaker(pageable.getSort()));
    }

    static Sort withTiebreaker(Sort sort) {
        if (sort.isUnsorted()) {
            return Sort.by(Sort.Direction.ASC, TIEBREAKER);
        }

        boolean hasId = sort.stream().anyMatch(order -> TIEBREAKER.equals(order.getProperty()));
        if (hasId) {
            return sort;
        }

        Sort.Direction last = sort.stream().reduce((first, second) -> second).orElseThrow().getDirection();
        return sort.and(Sort.by(last, TIEBREAKER));
    }
}
