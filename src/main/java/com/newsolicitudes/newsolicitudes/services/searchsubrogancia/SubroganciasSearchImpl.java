package com.newsolicitudes.newsolicitudes.services.searchsubrogancia;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import com.newsolicitudes.newsolicitudes.dto.SearchSubroganciResponse;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;

@Service
public class SubroganciasSearchImpl implements SubroganciasSearch {

    private final SubroganciaRepository subroganciaRepository;
    private final SearchMapper searchMapper;

    public SubroganciasSearchImpl(SubroganciaRepository subroganciaRepository, SearchMapper searchMapper) {
        this.subroganciaRepository = subroganciaRepository;
        this.searchMapper = searchMapper;
    }

    @Override
    public List<SearchSubroganciResponse> buscarSubrogancia(Integer rutJefe, Integer subrogante, Long idDepto) {

        return searchMapper.mapToDto(subroganciaRepository.findAll(filtros(rutJefe, subrogante, idDepto)));
    }

    @Override
    public Page<SearchSubroganciResponse> buscarPagina(Integer rutJefe, Integer subrogante, Long idDepto, Pageable pagina) {
        var resultado = subroganciaRepository.findAll(filtros(rutJefe, subrogante, idDepto), pagina);
        return new PageImpl<>(searchMapper.mapToDto(resultado.getContent()), pagina, resultado.getTotalElements());
    }

    private Specification<Subrogancia> filtros(Integer rutJefe, Integer subrogante, Long idDepto) {
        return SubroganciaSpec.hasRutJefe(rutJefe)
                .and(SubroganciaSpec.hasSubrogante(subrogante))
                .and(SubroganciaSpec.hasDepartamento(idDepto));
    }
}
