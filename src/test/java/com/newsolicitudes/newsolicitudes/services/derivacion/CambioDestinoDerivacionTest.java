package com.newsolicitudes.newsolicitudes.services.derivacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.dto.DepartamentoResponse;
import com.newsolicitudes.newsolicitudes.dto.NivelDepartamento;
import com.newsolicitudes.newsolicitudes.entities.Derivacion;
import com.newsolicitudes.newsolicitudes.entities.EntradaDerivacion;
import com.newsolicitudes.newsolicitudes.entities.Solicitud;
import com.newsolicitudes.newsolicitudes.repositories.CambioDestinoDerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.DerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.EntradaDerivacionRepository;
import com.newsolicitudes.newsolicitudes.repositories.SolicitudRepository;
import com.newsolicitudes.newsolicitudes.services.apidepartamento.ApiDepartamentoService;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

import jakarta.persistence.EntityManagerFactory;

@SpringJUnitConfig(CambioDestinoDerivacionTest.Config.class)
class CambioDestinoDerivacionTest {
    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = SolicitudRepository.class)
    static class Config {
        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory() {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:cambio;DB_CLOSE_DELAY=-1", "sa", ""));
            factory.setPackagesToScan("com.newsolicitudes.newsolicitudes.entities");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }
    }

    @Autowired SolicitudRepository solicitudes;
    @Autowired DerivacionRepository derivaciones;
    @Autowired EntradaDerivacionRepository entradas;
    @Autowired CambioDestinoDerivacionRepository cambios;
    @Autowired JpaTransactionManager transacciones;

    @Test
    void mueveSoloAUnSuperiorYConservaAuditoriaAlQuitarLaRecepcion() {
        Solicitud solicitud = new Solicitud();
        solicitud.setEstado(Solicitud.EstadoSolicitud.PENDIENTE);
        solicitudes.saveAndFlush(solicitud);
        Derivacion anterior = new Derivacion();
        anterior.setSolicitud(solicitud);
        anterior.setIdDepto(10L);
        anterior.setTipo(Derivacion.TipoDerivacion.VISACION);
        anterior.setEstadoDerivacion(Derivacion.EstadoDerivacion.PENDIENTE);
        anterior.setFechaDerivacion(FechaUtils.fechaActual());
        derivaciones.saveAndFlush(anterior);
        Long idRecepcion = entradas.saveAndFlush(
                new EntradaDerivacion(anterior, FechaUtils.fechaActual(), 101)).getId();

        var departamentos = mock(ApiDepartamentoService.class);
        DepartamentoResponse subdireccion = departamento(20L, 30L, NivelDepartamento.SUBDIRECCION);
        when(departamentos.obtenerDepartamento(10L)).thenReturn(departamento(10L, 20L, NivelDepartamento.DEPARTAMENTO));
        when(departamentos.obtenerDepartamento(20L)).thenReturn(subdireccion);
        when(departamentos.obtenerDepartamento(30L)).thenReturn(departamento(30L, 40L, NivelDepartamento.DIRECCION));
        var flujo = mock(DerivacionService.class);
        when(flujo.determinaTipoDerivacionFinal(eq(subdireccion), any())).thenReturn(Derivacion.TipoDerivacion.FIRMA);
        var servicio = new CambioDestinoDerivacionService(derivaciones, entradas, cambios,
                departamentos, flujo, transacciones);

        var opciones = servicio.opciones(solicitud.getId());
        assertEquals(List.of(20L, 30L), opciones.destinos().stream().map(d -> d.id()).toList());
        assertEquals(idRecepcion, opciones.recepcionId());
        rechazar(servicio, solicitud.getId(), anterior.getId(), 40L, idRecepcion, 422);
        rechazar(servicio, solicitud.getId(), anterior.getId(), 50L, idRecepcion, 422);
        verify(departamentos, never()).obtenerDepartamento(40L);
        verify(departamentos, never()).obtenerDepartamento(50L);
        rechazar(servicio, solicitud.getId(), anterior.getId(), 20L, null, 409);
        assertEquals(idRecepcion, servicio.opciones(solicitud.getId()).recepcionId());

        servicio.cambiar(solicitud.getId(),
                new CambioDestinoDerivacionService.Peticion(anterior.getId(), 20L, idRecepcion), "555");

        var resultado = servicio.opciones(solicitud.getId());
        assertEquals(List.of(30L), resultado.destinos().stream().map(d -> d.id()).toList());
        var nueva = derivaciones.findById(resultado.derivacionId()).orElseThrow();
        assertEquals(20L, nueva.getIdDepto());
        assertEquals(Derivacion.TipoDerivacion.FIRMA, nueva.getTipo());
        assertFalse(entradas.existsByDerivacionId(nueva.getId()));
        assertFalse(entradas.existsByDerivacionId(anterior.getId()));
        assertEquals(0, derivaciones.findByIdDeptoIn(List.of(10L), null, PageRequest.of(0, 10)).getTotalElements());
        assertEquals(1, derivaciones.findUnreadByIdDeptoIn(List.of(20L), null, PageRequest.of(0, 10)).getTotalElements());
        assertEquals(Derivacion.EstadoDerivacion.ANULADA,
                derivaciones.findById(anterior.getId()).orElseThrow().getEstadoDerivacion());
        assertEquals("555", resultado.cambios().getFirst().rutOperador());
        assertEquals(anterior.getId(), resultado.cambios().getFirst().anterior());
        assertEquals(nueva.getId(), resultado.cambios().getFirst().nueva());
        rechazar(servicio, solicitud.getId(), anterior.getId(), 20L, idRecepcion, 409);
    }

    private static void rechazar(CambioDestinoDerivacionService servicio, Long solicitud, Long derivacion,
            Long destino, Long recepcion, int estado) {
        var fallo = assertThrows(ResponseStatusException.class, () -> servicio.cambiar(solicitud,
                new CambioDestinoDerivacionService.Peticion(derivacion, destino, recepcion), "555"));
        assertEquals(estado, fallo.getStatusCode().value());
    }

    private static DepartamentoResponse departamento(Long id, Long superior, NivelDepartamento nivel) {
        var departamento = new DepartamentoResponse();
        departamento.setId(id);
        departamento.setNombre("Departamento " + id);
        departamento.setIdDeptoSuperior(superior);
        departamento.setNivelDepartamento(nivel.name());
        return departamento;
    }
}
