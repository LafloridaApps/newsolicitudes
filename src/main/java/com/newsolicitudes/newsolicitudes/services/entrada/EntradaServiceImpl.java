package com.newsolicitudes.newsolicitudes.services.entrada;


import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.dto.EntradaRequest;
import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.EntradaDerivacion;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.EntradaDerivacionRepository;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;
import com.newsolicitudes.newsolicitudes.utlils.RepositoryUtils;

@Service
public class EntradaServiceImpl implements EntradaService {

    private final EntradaDerivacionRepository entradaRepository;
    private final DerivacionRepository derivacionRepository;

    public EntradaServiceImpl(EntradaDerivacionRepository entradaRepository,
            DerivacionRepository derivacionRepository) {
        this.entradaRepository = entradaRepository;
        this.derivacionRepository = derivacionRepository;
    }

    @Override
    @Transactional
    public void createEntrada(EntradaRequest request) {

        Derivacion derivacion = getDerivacionById(request.getIdDerivacion());

        if (derivacion.getEstadoDerivacion() == Derivacion.EstadoDerivacion.ANULADA) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La derivación ya no admite recepción.");
        }
        entradaRepository.save(new EntradaDerivacion(derivacion, FechaUtils.fechaActual(), request.getRutFuncionario()));

    }

    private Derivacion getDerivacionById(Long id) {
        return RepositoryUtils.findOrThrow(derivacionRepository.bloquearPorId(id),
                String.format("Derivacion %d no existe", id));

    }

}
