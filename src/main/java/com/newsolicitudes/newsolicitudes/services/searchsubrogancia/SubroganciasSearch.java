package com.newsolicitudes.newsolicitudes.services.searchsubrogancia;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.newsolicitudes.newsolicitudes.dto.SearchSubroganciResponse;

public interface SubroganciasSearch {

    List<SearchSubroganciResponse> buscarSubrogancia(Integer rutJefe, Integer subrogante, Long idDepto);

    Page<SearchSubroganciResponse> buscarPagina(Integer rutJefe, Integer subrogante, Long idDepto, Pageable pagina);

}
