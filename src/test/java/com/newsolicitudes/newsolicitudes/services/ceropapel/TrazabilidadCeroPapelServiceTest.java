package com.newsolicitudes.newsolicitudes.services.ceropapel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.newsolicitudes.newsolicitudes.controllers.TrazabilidadCeroPapelController;
import com.newsolicitudes.newsolicitudes.controllers.handlerexceptions.HandlerExceptions;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:trazabilidad;DB_CLOSE_DELAY=-1")
class TrazabilidadCeroPapelServiceTest {
    @Autowired private SubroganciaRepository subrogancias;
    @Autowired private TrazabilidadCeroPapelService trazabilidad;
    @Autowired private TrazabilidadCeroPapelController controlador;
    @Autowired private HandlerExceptions errores;
    @Autowired private ApplicationEventPublisher eventos;
    @Autowired private PlatformTransactionManager transacciones;

    @Test
    void persisteAlTerminarLaTransaccionYPaginaSoloElRegistroSolicitado() {
        var fecha = LocalDate.of(2027, 1, 2);
        var subrogancia = subrogancias.saveAndFlush(new Subrogancia(201, fecha, fecha, 100, 8L));
        var otra = subrogancias.saveAndFlush(new Subrogancia(202, fecha, fecha, 100, 9L));
        try {
            String operacion = UUID.randomUUID().toString();
            new TransactionTemplate(transacciones).executeWithoutResult(tx -> {
                subrogancias.findForUpdate(subrogancia.getId()).orElseThrow();
                for (int indice = 0; indice < 21; indice++) {
                    publicar(subrogancia.getId(), operacion, indice);
                }
                assertEquals(0, trazabilidad.consultar(subrogancia.getId(), 0).eventos().size());
            });
            publicar(otra.getId(), UUID.randomUUID().toString(), 50);

            var primera = trazabilidad.consultar(subrogancia.getId(), 0);
            var segunda = trazabilidad.consultar(subrogancia.getId(), 1);
            assertEquals(2, primera.totalPaginas());
            assertEquals(20, primera.eventos().size());
            assertEquals(20L, primera.eventos().getFirst().duracionMs());
            assertEquals(operacion, primera.eventos().getFirst().operacionId());
            assertEquals(1, segunda.eventos().size());
            assertEquals(0L, segunda.eventos().getFirst().duracionMs());
        } finally {
            subrogancias.deleteById(subrogancia.getId());
            subrogancias.deleteById(otra.getId());
        }
    }

    @Test
    void rechazaLaConsultaSinSesion() throws Exception {
        MockMvcBuilders.standaloneSetup(controlador).setControllerAdvice(errores).build()
                .perform(get("/solicitudes/subrogancia/768/traza-ceropapel"))
                .andExpect(status().isUnauthorized());
    }

    private void publicar(Long id, String operacion, long duracion) {
        eventos.publishEvent(new TrazabilidadCeroPapelService.Evento(id, Instant.now(), operacion,
                UUID.randomUUID().toString(), "MANUAL", "activarSubrogancia.php", "OK", null, 200, duracion));
    }
}
