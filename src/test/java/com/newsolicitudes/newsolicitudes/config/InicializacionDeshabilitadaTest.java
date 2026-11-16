package com.newsolicitudes.newsolicitudes.config;

import com.newsolicitudes.newsolicitudes.repositories.ModuloRepository;
import com.newsolicitudes.newsolicitudes.repositories.ConfiguracionCeroPapelRepository;
import com.newsolicitudes.newsolicitudes.services.ceropapel.CeroPapelClaveService;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.services.ceropapel.ConfiguracionCeroPapelService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class InicializacionDeshabilitadaTest {
    private final ModuloRepository modulos = mock(ModuloRepository.class);
    private final SolicitudRepository solicitudes = mock(SolicitudRepository.class);
    private final ConfiguracionCeroPapelRepository configuraciones = mock(ConfiguracionCeroPapelRepository.class);
    private final CeroPapelProperties properties = new CeroPapelProperties();
    private final ConfiguracionCeroPapelService configuracion = new ConfiguracionCeroPapelService(
            configuraciones, properties, new CeroPapelClaveService(properties));
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(ModuloSolicitudTercerosConfig.class, CeroPapelConfiguracionInicial.class)
            .withBean(ModuloRepository.class, () -> modulos)
            .withBean(SolicitudRepository.class, () -> solicitudes)
            .withBean(ConfiguracionCeroPapelService.class, () -> configuracion);

    @Test
    void desarrolloLocalPuedeArrancarSinInicializadoresQueEscribenDatos() {
        context.withPropertyValues("app.inicializacion.habilitada=false").run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBeansOfType(ApplicationRunner.class)).isEmpty();
            verifyNoInteractions(modulos, solicitudes, configuraciones);
        });
    }

    @Test
    void conservaLosInicializadoresPorDefectoEnLosOtrosEntornos() {
        context.run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBeansOfType(ApplicationRunner.class)).hasSize(3);
        });
    }
}
