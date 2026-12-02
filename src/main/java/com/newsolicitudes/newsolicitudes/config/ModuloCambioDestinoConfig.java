package com.newsolicitudes.newsolicitudes.config;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.newsolicitudes.newsolicitudes.entities.Modulo;
import com.newsolicitudes.newsolicitudes.repositories.ModuloRepository;
import com.newsolicitudes.newsolicitudes.services.derivacion.CambioDestinoDerivacionService;

@Configuration
@ConditionalOnProperty(name = "app.inicializacion.habilitada", havingValue = "true", matchIfMissing = true)
public class ModuloCambioDestinoConfig {
    @Bean
    ApplicationRunner registrarModuloCambioDestino(ModuloRepository modulos) {
        return args -> {
            String nombre = CambioDestinoDerivacionService.PERMISO;
            if (modulos.findByNombre(nombre).isEmpty()) {
                modulos.save(new Modulo(nombre));
            }
        };
    }
}
