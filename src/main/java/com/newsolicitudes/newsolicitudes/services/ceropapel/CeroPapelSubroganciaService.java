package com.newsolicitudes.newsolicitudes.services.ceropapel;

import com.newsolicitudes.newsolicitudes.repositories.PerfilDepartamentoCeroPapelRepository;
import com.newsolicitudes.newsolicitudes.services.departamento.DepartamentoService;
import org.springframework.context.ApplicationEventPublisher;
import com.newsolicitudes.newsolicitudes.entities.PerfilDepartamentoCeroPapel;
import com.newsolicitudes.newsolicitudes.exceptions.SubroganciaException;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import com.newsolicitudes.newsolicitudes.dto.SubroganciaCreadaResponse.ConsultaCeroPapel;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.reactive.function.client.WebClient;
import com.newsolicitudes.newsolicitudes.config.CeroPapelProperties;
import com.newsolicitudes.newsolicitudes.entities.Subrogancia;
import com.newsolicitudes.newsolicitudes.repositories.SubroganciaRepository;
import com.newsolicitudes.newsolicitudes.utlils.FechaUtils;

@Service
public class CeroPapelSubroganciaService {
    private static final String MDC_OPERACION = "ceroPapelOperacion";
    private static final Duration PLAZO_VERIFICACION = Duration.ofSeconds(5);
    private static final Set<String> ESTADOS_PROGRAMACION = Set.of(
            "pendiente", "en_ejecucion", "iniciada", "finalizada", "cancelada", "fallida");
    private static final Set<String> MODOS_CONSULTABLES = Set.of("programada", "inmediata_con_termino");
    private static final String CONSULTAR_TAREA = "consultarProgramacionSubrogancia.php";
    private static final String ACTIVAR = "activarSubrogancia.php";
    private static final String CANCELAR_TAREA = "caducarSubrogancia.php";
    private static final String MDC_REGISTRO = "ceroPapelRegistro";
    private static final String MDC_ORIGEN = "ceroPapelOrigen";
    private static final String TAREA_ID = "tare_id";
    private static final String ESTADO = "estado";
    private static final String PERFILES = "perfiles";
    private static final String TOKEN = "token";
    private static final String PERFIL_ID = "perf_id";
    private static final Logger logger = LoggerFactory.getLogger(CeroPapelSubroganciaService.class);
    private final WebClient.Builder clientBuilder;
    private final CeroPapelConfiguracion configuracion;
    private final ThreadLocal<CeroPapelConfiguracion.Conexion> conexionActual = new ThreadLocal<>();

    private static class IntegracionDesactivadaException extends org.springframework.web.server.ResponseStatusException {
        IntegracionDesactivadaException() {
            super(org.springframework.http.HttpStatus.CONFLICT,
                    "Integración Cero Papel desactivada. Registro guardado solo localmente.");
        }
    }
    private final CeroPapelProperties properties;
    private final SubroganciaRepository repository;
    private final PerfilDepartamentoCeroPapelRepository relaciones;
    private final DepartamentoService departamentos;
    private final ApplicationEventPublisher events;
    private static class AltaNoConfirmada extends IllegalStateException {
        AltaNoConfirmada(String mensaje) {
            super(mensaje);
        }
    }

    private static class AltaRechazada extends IllegalStateException {
        AltaRechazada(String mensaje) {
            super(mensaje);
        }
    }

    private static class SubroganteSinPerfilException extends IllegalStateException {
        SubroganteSinPerfilException() {
            super("El subrogante no tiene un perfil activo disponible en CeroPapel. Solicite su habilitación en demo o seleccione otro funcionario de prueba");
        }
    }
    private static class PerfilPendienteException extends IllegalStateException {
        PerfilPendienteException() { super("Seleccione y confirme el cargo en el mantenedor de subrogancias"); }
    }


    public CeroPapelSubroganciaService(WebClient.Builder builder, CeroPapelProperties properties,
            SubroganciaRepository repository,
            PerfilDepartamentoCeroPapelRepository relaciones,
            DepartamentoService departamentos,
            ApplicationEventPublisher events, CeroPapelConfiguracion configuracion) {
        this.relaciones = relaciones;
        this.departamentos = departamentos;
        this.events = events;
        this.properties = properties;
        this.repository = repository;
        this.clientBuilder = builder;
        this.configuracion = configuracion;
    }

    // Enviar únicamente después del commit que guarda la subrogancia local.
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void enviar(SubroganciaCeroPapelEvent event) {
        try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, event.origen().name());
                var registro = org.slf4j.MDC.putCloseable(MDC_REGISTRO, String.valueOf(event.subroganciaId()));
                var operacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, java.util.UUID.randomUUID().toString())) {
            procesarEnvio(event);
        }
    }

    private void procesarEnvio(SubroganciaCeroPapelEvent event) {
        logger.info("CeroPapel envio inicio subroganciaLocal={} origen={} operacionId={}",
                event.subroganciaId(), event.origen(), org.slf4j.MDC.get(MDC_OPERACION));
        try {
            Subrogancia subrogancia = repository.findForUpdate(event.subroganciaId()).orElse(null);
            if (subrogancia == null || (subrogancia.getCeroPapelEstado() != null
                    && !"PENDIENTE_ENVIO".equals(subrogancia.getCeroPapelEstado()))) {
                logger.info("CeroPapel envio omitido subroganciaLocal={} origen={} motivo=ausente_o_procesada",
                        event.subroganciaId(), event.origen());
                return;
            }
            registrarTraza(null, "ENVIO", "INICIO", null, null, null);
            ejecutarEnvio(subrogancia);
            repository.save(subrogancia);
            registrarTraza(null, "ENVIO", subrogancia.getCeroPapelEstado(), null, null, null);
            logger.info("CeroPapel envio fin subroganciaLocal={} origen={} estado={} operacionId={}",
                    event.subroganciaId(), event.origen(), subrogancia.getCeroPapelEstado(), org.slf4j.MDC.get(MDC_OPERACION));
        } catch (RuntimeException e) {
            registrarTraza(null, "ENVIO", "ERROR_LOCAL", "PERSISTENCIA", null, null);
            // El alta local ya fue confirmada: el fallo posterior se informa mediante el log.
            logger.error("CeroPapel envio fallo subroganciaLocal={} origen={} tipo={}",
                    event.subroganciaId(), event.origen(), e.getClass().getSimpleName());
        }
    }

    private void ejecutarEnvio(Subrogancia subrogancia) {
        try {
            conexionActual.set(configuracion.obtenerConexion());
            exigirHabilitada();
            programarSubrogancia(subrogancia);
        } catch (Exception e) {
            registrarError(subrogancia, e);
        } finally {
            conexionActual.remove();
        }
    }

    private void programarSubrogancia(Subrogancia subrogancia) {
        // No convertir a inmediata: esa modalidad pierde el término automático del período.
        validarFechas(subrogancia);
        String token = autenticar();
        Map<String, Object> perfiles = obtenerPerfiles(token, subrogancia.getJefeDepartamento());
        Long perfilId = resolverPerfil(subrogancia, perfiles.get(PERFILES));
        validarSubrogante(token, subrogancia.getSubrogante());
        subrogancia.setCeroPapelPerfilId(perfilId);
        Map<String, Object> resultado = llamar(ACTIVAR, Map.of(
                TOKEN, token, PERFIL_ID, perfilId, "rut", subrogancia.getSubrogante(),
                "fecha_inicio", subrogancia.getFechaInicio() + " 00:00:00",
                "fecha_fin", subrogancia.getFechaFin() + " 23:59:59"));
        if ("ERROR".equals(resultado.get(ESTADO))) {
            throw new AltaRechazada("Cero Papel rechazó la subrogancia (" + codigoSeguro(resultado)
                    + "): " + texto(resultado.get("msg")));
        }
        Long tareaId;
        Long subroganciaId;
        try {
            tareaId = numero(resultado.get(TAREA_ID));
            subroganciaId = numero(resultado.get("subr_id"));
        } catch (NumberFormatException error) {
            throw altaNoConfirmada();
        }
        boolean inmediata = "inmediata_con_termino".equals(resultado.get("modo"));
        if (!"OK".equals(resultado.get(ESTADO)) || tareaId == null || tareaId <= 0
                || (inmediata ? subroganciaId == null || subroganciaId <= 0 : !"programada".equals(resultado.get("modo")))) {
            throw altaNoConfirmada();
        }
        subrogancia.setCeroPapelTareaId(tareaId);
        subrogancia.setCeroPapelSubroganciaId(subroganciaId);
        subrogancia.setCeroPapelEstado("ENVIADA");
        subrogancia.setCeroPapelDetalle(inmediata
                ? "Subrogancia iniciada en Cero Papel con término automático"
                : "Subrogancia programada correctamente en CeroPapel");
        logger.info("CeroPapel alta confirmada operacionId={} subroganciaLocal={} modo={} perf_id={} tare_id={} subr_id={} existente={}",
                org.slf4j.MDC.get(MDC_OPERACION), subrogancia.getId(), inmediata ? "inmediata_con_termino" : "programada",
                perfilId, tareaId, subroganciaId, Boolean.TRUE.equals(resultado.get("existente")));
    }

    private AltaNoConfirmada altaNoConfirmada() {
        logger.warn("CeroPapel alta sin confirmar operacionId={} resultado=INCIERTO tipo=CONTRATO_RESPUESTA",
                org.slf4j.MDC.get(MDC_OPERACION));
        return new AltaNoConfirmada("Cero Papel devolvió una respuesta que no permite confirmar el alta.");
    }

    private void validarFechas(Subrogancia subrogancia) {
        var ahora = FechaUtils.getCurrentDateTime();
        if (subrogancia.getFechaInicio().isBefore(ahora.toLocalDate())
                || subrogancia.getFechaFin().isBefore(subrogancia.getFechaInicio())
                || !subrogancia.getFechaFin().atTime(23, 59, 59).isAfter(ahora)) {
            throw new SubroganciaException("El período debe comenzar hoy o después y terminar en el futuro");
        }
    }

    private void registrarError(Subrogancia subrogancia, Exception e) {
        String estadoError = "ERROR";
        if (e instanceof IntegracionDesactivadaException) {
            estadoError = "DESACTIVADA";
        } else if (e instanceof PerfilPendienteException) {
            estadoError = "PENDIENTE_PERFIL";
        } else if (e instanceof SubroganteSinPerfilException) {
            estadoError = "SIN_PERFIL_SUBROGANTE";
        } else if (e instanceof AltaNoConfirmada) {
            estadoError = "ENVIO_INCIERTO";
        } else if (e instanceof AltaRechazada) {
            estadoError = "RECHAZADA";
        }
        subrogancia.setCeroPapelEstado(estadoError);
        if (e instanceof CeroPapelClaveService.ErrorCifrado) {
            registrarTraza(null, "CONFIGURACION", "ERROR_LOCAL", "ERROR_CIFRADO", null, null);
        } else if (e instanceof SubroganciaException) {
            registrarTraza(null, "VALIDACION", "ERROR_LOCAL", "VALIDACION_LOCAL", null, null);
        }
        String detalle = detalleError(e);
        subrogancia.setCeroPapelDetalle(detalle == null ? "Error de integración" : detalle.substring(0, Math.min(1900, detalle.length())));
        // Los errores de transporte pueden contener datos de la petición: no imprimirlos completos.
        if (e instanceof IntegracionDesactivadaException) {
            logger.info("CeroPapel subroganciaLocal={} integración desactivada: solo registro local", subrogancia.getId());
        } else if (e instanceof PerfilPendienteException) {
            logger.info("CeroPapel subroganciaLocal={} pendiente de selección de cargo en el mantenedor", subrogancia.getId());
        } else {
            logger.warn("CeroPapel subroganciaLocal={} operacionId={} resultado={} tipo={}", subrogancia.getId(),
                    org.slf4j.MDC.get(MDC_OPERACION), e instanceof SubroganciaException ? "VALIDACION_LOCAL" : estadoError,
                    e.getClass().getSimpleName());
        }
    }

    private String detalleError(Exception error) {
        if (error instanceof IntegracionDesactivadaException desactivada) return desactivada.getReason();
        if (error instanceof IllegalStateException || error instanceof SubroganciaException) return error.getMessage();
        return "No se pudo confirmar el envío a CeroPapel. Revise la conexión antes de repetir la operación";
    }

    private void validarSubrogante(String token, Integer rut) {
        // getPerfilesRUT no entrega el identificador de institución: no confundir unidad con institución.
        // La pertenencia a la institución del cargo se valida finalmente en activarSubrogancia.
        Map<String, Object> respuesta = obtenerPerfiles(token, rut);
        if (perfiles(respuesta.get(PERFILES)).isEmpty()) throw new SubroganteSinPerfilException();
    }

    private String autenticar() {
        return autenticar(Duration.ofSeconds(30));
    }

    private String autenticar(Duration plazo) {
        if (conexion().clave().isBlank()) throw new IllegalStateException("Configure CEROPAPEL_PASSWORD en el servidor");
        Map<String, Object> auth = llamar("autenticacion.php", Map.of(
                "usuario", conexion().usuario(), "pass", conexion().clave()), plazo);
        verificar(auth);
        Object token = auth.get(TOKEN);
        if (token == null || token.toString().isBlank()) throw new IllegalStateException("CeroPapel no entregó token");
        return token.toString();
    }

    private Map<String, Object> obtenerPerfiles(String token, Integer rut) {
        Map<String, Object> respuesta = llamar("getPerfilesRUT.php", Map.of(TOKEN, token, "rut", rut));
        verificar(respuesta);
        return respuesta;
    }

    private List<ComparadorPerfilCeroPapel.Perfil> perfiles(Object datos) {
        if (!(datos instanceof List<?> lista)) return List.of();
        return lista.stream().filter(Map.class::isInstance).map(Map.class::cast)
                .map(p -> new ComparadorPerfilCeroPapel.Perfil(
                        numero(p.get(p.containsKey("codigo") ? "codigo" : PERFIL_ID)),
                        texto(p.get("perf_nombre")), texto(p.get("uni_nombre"))))
                .filter(p -> p.id() != null).distinct().toList();
    }

    private String texto(Object value) { return value == null ? "" : value.toString(); }

    private Long resolverPerfil(Subrogancia subrogancia, Object datos) {
        var opciones = opciones(subrogancia, perfiles(datos));
        if (opciones.perfilSugerido() == null) throw new PerfilPendienteException();
        logger.info("CeroPapel departamento={} cargo seleccionado={}", subrogancia.getIdDepto(), opciones.perfilSugerido());
        return opciones.perfilSugerido();
    }

    private ComparadorPerfilCeroPapel.Opciones opciones(Subrogancia subrogancia,
            List<ComparadorPerfilCeroPapel.Perfil> perfiles) {
        String nombre = departamentos.getDepartamentoById(subrogancia.getIdDepto()).getNombre();
        Long guardado = relaciones.findById(subrogancia.getIdDepto())
                .filter(r -> conexion().url().equals(r.getAmbiente()))
                .map(PerfilDepartamentoCeroPapel::getPerfilId)
                .orElse(perfilConfigurado(subrogancia.getIdDepto()));
        Long elegido;
        if (guardado != null) {
            // Una relación obsoleta debe confirmarse nuevamente, sin reemplazarla silenciosamente.
            elegido = perfiles.stream().anyMatch(p -> guardado.equals(p.id())) ? guardado : null;
        } else {
            elegido = ComparadorPerfilCeroPapel.comparar(nombre, perfiles);
        }
        return new ComparadorPerfilCeroPapel.Opciones(nombre, elegido, perfiles);
    }

    private Long perfilConfigurado(Long departamentoId) {
        if (!conexion().url().equals(properties.getBaseUrl())) return null;
        return properties.getPerfilesPorDepartamento().get(departamentoId);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Subrogancia consultarRegistro(Long id) { return buscar(id); }

    public ConsultaCeroPapel verificarAltaManual(Subrogancia registro) {
        Long tarea = registro.getCeroPapelTareaId();
        if (!"ENVIADA".equals(registro.getCeroPapelEstado()) || tarea == null) return null;

        String referencia = java.util.UUID.randomUUID().toString();
        try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, "VERIFICACION_ALTA_MANUAL");
                var local = org.slf4j.MDC.putCloseable(MDC_REGISTRO, registro.getId().toString());
                var operacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, referencia)) {
            conexionActual.set(configuracion.obtenerConexion());
            String token = autenticar(PLAZO_VERIFICACION);
            var respuesta = llamar(CONSULTAR_TAREA, Map.of(TOKEN, token, TAREA_ID, tarea), PLAZO_VERIFICACION);
            ConsultaCeroPapel consulta = verificarRespuestaTarea(registro, respuesta, referencia);
            registrarTraza(null, "VERIFICACION_TAREA", consulta.estadoProgramacion().toUpperCase(java.util.Locale.ROOT), null, null, null);
            logger.info("CeroPapel tarea verificada operacionId={} subroganciaLocal={} tare_id={} estado_programacion={} subr_id={}",
                    referencia, registro.getId(), tarea, consulta.estadoProgramacion(), consulta.subroganciaId());
            return consulta;
        } catch (RuntimeException error) {
            try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, "VERIFICACION_ALTA_MANUAL");
                    var local = org.slf4j.MDC.putCloseable(MDC_REGISTRO, registro.getId().toString());
                    var operacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, referencia)) {
                registrarTraza(null, "VERIFICACION_TAREA", "SIN_CONFIRMACION", null, null, null);
            }
            logger.warn("CeroPapel tarea sin verificar operacionId={} subroganciaLocal={} tare_id={} tipo={}",
                    referencia, registro.getId(), tarea, error.getClass().getSimpleName());
            return new ConsultaCeroPapel(Instant.now(), referencia, null, null, null, null, null, null, null, null);
        } finally {
            conexionActual.remove();
        }
    }

    private ConsultaCeroPapel verificarRespuestaTarea(Subrogancia registro, Map<String, Object> respuesta,
            String referencia) {
        verificar(respuesta);
        String estado = texto(respuesta.get("estado_programacion"));
        String modo = texto(respuesta.get("modo"));
        Long subrogancia = numero(respuesta.get("subr_id"));
        if (!registro.getCeroPapelTareaId().equals(numero(respuesta.get(TAREA_ID)))
                || registro.getCeroPapelPerfilId() == null
                || !registro.getCeroPapelPerfilId().equals(numero(respuesta.get(PERFIL_ID)))
                || registro.getSubrogante() == null
                || !Long.valueOf(registro.getSubrogante()).equals(numero(respuesta.get("rut_subrogante")))
                || !ESTADOS_PROGRAMACION.contains(estado) || !MODOS_CONSULTABLES.contains(modo)
                || (registro.getCeroPapelSubroganciaId() != null && !registro.getCeroPapelSubroganciaId().equals(subrogancia))) {
            throw new IllegalStateException("La tarea consultada no coincide con el alta.");
        }

        String motivo = texto(respuesta.get("motivo"));
        return new ConsultaCeroPapel(Instant.now(), referencia, estado, modo, subrogancia,
                fechaRemota(respuesta, "fecha_inicio"), fechaRemota(respuesta, "fecha_fin"),
                fechaRemota(respuesta, "fecha_inicio_real"), fechaRemota(respuesta, "fecha_termino_real"),
                "fallida".equals(estado) && !motivo.isBlank() ? motivo.substring(0, Math.min(500, motivo.length())) : null);
    }

    private String fechaRemota(Map<String, Object> respuesta, String campo) {
        String fecha = texto(respuesta.get(campo));
        return fecha.matches("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}") ? fecha : null;
    }

    @Transactional(readOnly = true)
    public ComparadorPerfilCeroPapel.Opciones consultarOpciones(Long id) {
        try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, "CONSULTA_MANUAL");
                var registro = org.slf4j.MDC.putCloseable(MDC_REGISTRO, String.valueOf(id));
                var operacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, java.util.UUID.randomUUID().toString())) {
            conexionActual.set(configuracion.obtenerConexion());
            exigirHabilitada();
            var s = buscar(id);
            return opciones(s, perfiles(obtenerPerfiles(autenticar(), s.getJefeDepartamento()).get(PERFILES)));
        } finally {
            conexionActual.remove();
        }
    }

    @Transactional
    public void confirmarPerfil(Long id, Long perfilId) {
        try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, "CONFIRMACION_MANUAL");
                var registro = org.slf4j.MDC.putCloseable(MDC_REGISTRO, String.valueOf(id));
                var operacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, java.util.UUID.randomUUID().toString())) {
            conexionActual.set(configuracion.obtenerConexion());
            exigirHabilitada();
            guardarPerfilConfirmado(id, perfilId);
        } finally {
            conexionActual.remove();
        }
    }

    private void guardarPerfilConfirmado(Long id, Long perfilId) {
        // Serializar la confirmación evita que dos clics programen el mismo registro dos veces.
        var s = repository.findForUpdate(id).orElseThrow(() ->
                new SubroganciaException("No existe la subrogancia"));
        if (!("PENDIENTE_PERFIL".equals(s.getCeroPapelEstado())
                || ("ERROR".equals(s.getCeroPapelEstado()) && s.getCeroPapelPerfilId() == null))) {
            throw new SubroganciaException(
                    "El registro no está pendiente de selección de cargo. Revise el resultado anterior antes de reenviar");
        }
        validarFechas(s);
        var activos = perfiles(obtenerPerfiles(autenticar(), s.getJefeDepartamento()).get(PERFILES));
        if (perfilId == null || activos.stream().noneMatch(p -> perfilId.equals(p.id()))) {
            throw new SubroganciaException("Seleccione un cargo activo del jefe");
        }
        relaciones.save(new PerfilDepartamentoCeroPapel(
                s.getIdDepto(), perfilId, conexion().url()));
        s.setCeroPapelEstado("PENDIENTE_ENVIO");
        repository.save(s);
        events.publishEvent(new SubroganciaCeroPapelEvent(s.getId(), SubroganciaCeroPapelEvent.Origen.CONFIRMACION_MANUAL));
    }

    record ProgramacionOriginal(Long id, Long perfil, Long tarea, Integer rut,
            java.time.LocalDate inicio, java.time.LocalDate fin) {}

    record ReemplazoConfirmado(Long tarea, Long subrogancia, boolean inmediata) {}

    static class ReprogramacionRechazada extends RuntimeException {
        ReprogramacionRechazada(String mensaje) {
            super(mensaje);
        }
    }

    ReemplazoConfirmado reprogramar(String operacion, ProgramacionOriginal original,
            ReprogramacionCeroPapelService.Solicitud cambio) {
        try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, "REPROGRAMACION_SOPORTE");
                var registro = org.slf4j.MDC.putCloseable(MDC_REGISTRO, original.id().toString());
                var correlacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, operacion)) {
            String token;
            try {
                conexionActual.set(configuracion.obtenerConexion());
                exigirHabilitada();
                token = autenticar();
                validarProgramacionOriginal(original, token);
                validarSubrogante(token, cambio.rutSubrogante());
            } catch (ReprogramacionRechazada error) {
                throw error;
            } catch (RuntimeException error) {
                throw new ReprogramacionRechazada("La verificación previa falló. Revise los logs de la operación.");
            }
            return enviarReemplazo(original, cambio, token);
        } finally {
            conexionActual.remove();
        }
    }

    private void validarProgramacionOriginal(ProgramacionOriginal original, String token) {
        var tarea = llamar(CONSULTAR_TAREA, Map.of(TOKEN, token, TAREA_ID, original.tarea()));
        verificar(tarea);
        if (!"pendiente".equals(tarea.get("estado_programacion")) || !coincideProgramacion(original, tarea)) {
            throw new ReprogramacionRechazada("La programación remota ya no coincide con la programación local pendiente.");
        }
    }

    private boolean coincideProgramacion(ProgramacionOriginal original, Map<String, Object> tarea) {
        return original.tarea().equals(numero(tarea.get(TAREA_ID)))
                && original.perfil().equals(numero(tarea.get(PERFIL_ID)))
                && Long.valueOf(original.rut()).equals(numero(tarea.get("rut_subrogante")))
                && (original.inicio() + " 00:00:00").equals(tarea.get("fecha_inicio"))
                && (original.fin() + " 23:59:59").equals(tarea.get("fecha_fin"));
    }

    static class CancelacionRechazada extends RuntimeException {
        CancelacionRechazada(String mensaje) {
            super(mensaje);
        }
    }

    void cancelarTarea(String operacion, ProgramacionOriginal original, boolean soloConsultar) {
        try (var origen = org.slf4j.MDC.putCloseable(MDC_ORIGEN, "CANCELACION_MANUAL");
                var registro = org.slf4j.MDC.putCloseable(MDC_REGISTRO, original.id().toString());
                var correlacion = org.slf4j.MDC.putCloseable(MDC_OPERACION, operacion)) {
            conexionActual.set(obtenerConexionCancelacion());
            var parametros = prepararCancelacion(original);
            String estado = parametros.estado();
            if ("cancelada".equals(estado)) {
                registrarTraza(null, "CANCELACION", "CANCELADA", null, null, null);
                return;
            }
            if (soloConsultar) {
                throw new CancelacionRechazada("Cero Papel aún no confirma que la tarea esté cancelada. Se conserva el registro local.");
            }
            if (!"pendiente".equals(estado)) {
                throw new CancelacionRechazada("La tarea de Cero Papel ya no está pendiente. Se conserva el registro local.");
            }
            enviarCancelacion(original, parametros.token());
        } finally {
            conexionActual.remove();
        }
    }

    private CeroPapelConfiguracion.Conexion obtenerConexionCancelacion() {
        try {
            return configuracion.obtenerConexion();
        } catch (RuntimeException error) {
            throw new CancelacionRechazada("No se pudo cargar la conexión de Cero Papel. Se conserva el registro local.");
        }
    }

    private record CancelacionRemota(String token, String estado) {}

    private CancelacionRemota prepararCancelacion(ProgramacionOriginal original) {
        try {
            exigirHabilitada();
            String token = autenticar(PLAZO_VERIFICACION);
            var tarea = llamar(CONSULTAR_TAREA, Map.of(TOKEN, token, TAREA_ID, original.tarea()), PLAZO_VERIFICACION);
            verificar(tarea);
            String estado = texto(tarea.get("estado_programacion"));
            if (!"programada".equals(tarea.get("modo")) || !coincideProgramacion(original, tarea)
                    || tarea.get("subr_id") != null || !ESTADOS_PROGRAMACION.contains(estado)) {
                throw new CancelacionRechazada("La tarea remota no corresponde a la programación pendiente de este registro.");
            }
            return new CancelacionRemota(token, estado);
        } catch (CancelacionRechazada rechazo) {
            throw rechazo;
        } catch (RuntimeException error) {
            throw new CancelacionRechazada("No se pudo verificar la tarea en Cero Papel. Se conserva el registro local.");
        }
    }

    private void enviarCancelacion(ProgramacionOriginal original, String token) {
        var respuesta = llamar(CANCELAR_TAREA, Map.of(TOKEN, token, PERFIL_ID, original.perfil(),
                TAREA_ID, original.tarea()));
        if ("ERROR".equals(respuesta.get(ESTADO))) {
            throw new CancelacionRechazada("Cero Papel rechazó la cancelación (" + codigoSeguro(respuesta) + ").");
        }
        if (!"OK".equals(respuesta.get(ESTADO)) || !"programada_cancelada".equals(respuesta.get("modo"))
                || !original.perfil().equals(numero(respuesta.get(PERFIL_ID)))
                || !original.tarea().equals(numero(respuesta.get(TAREA_ID)))) {
            throw new IllegalStateException("Cero Papel no confirmó la cancelación de la tarea solicitada.");
        }
        registrarTraza(null, "CANCELACION", "CANCELADA", null, null, null);
        logger.info("CeroPapel tarea cancelada operacionId={} subroganciaLocal={} tare_id={}",
                org.slf4j.MDC.get(MDC_OPERACION), original.id(), original.tarea());
    }

    private ReemplazoConfirmado enviarReemplazo(ProgramacionOriginal original,
            ReprogramacionCeroPapelService.Solicitud cambio, String token) {
        var respuesta = llamar("reprogramarSubrogancia.php", Map.of(TOKEN, token, TAREA_ID, original.tarea(),
                PERFIL_ID, original.perfil(), "rut", cambio.rutSubrogante(),
                "fecha_inicio", cambio.fechaInicio() + " 00:00:00", "fecha_fin", cambio.fechaFin() + " 23:59:59"));
        if ("ERROR".equals(respuesta.get(ESTADO))) {
            throw new ReprogramacionRechazada("Cero Papel rechazó el reemplazo (" + codigoSeguro(respuesta) + ").");
        }
        Long tarea = numero(respuesta.get(TAREA_ID));
        Long subrogancia = numero(respuesta.get("subr_id"));
        boolean inmediata = "inmediata_con_termino".equals(respuesta.get("modo"));
        if (!"OK".equals(respuesta.get(ESTADO)) || tarea == null || tarea <= 0 || tarea.equals(original.tarea())
                || !original.tarea().equals(numero(respuesta.get("tare_id_anterior")))
                || !original.perfil().equals(numero(respuesta.get(PERFIL_ID)))
                || (inmediata ? subrogancia == null || subrogancia <= 0 : !"programada".equals(respuesta.get("modo")))) {
            throw new IllegalStateException("Respuesta de reemplazo incompleta o inesperada.");
        }
        logger.info("CeroPapel reemplazo remoto confirmado operacionId={} subroganciaLocal={} tare_id_anterior={} tare_id={} subr_id={} existente={}",
                org.slf4j.MDC.get(MDC_OPERACION), original.id(), original.tarea(), tarea, subrogancia,
                Boolean.TRUE.equals(respuesta.get("existente")));
        return new ReemplazoConfirmado(tarea, subrogancia, inmediata);
    }

    private Subrogancia buscar(Long id) {
        return repository.findById(id).orElseThrow(() ->
                new SubroganciaException("No existe la subrogancia"));
    }

    private CeroPapelConfiguracion.Conexion conexion() {
        var actual = conexionActual.get();
        if (actual == null) throw new IllegalStateException("No hay una operación de Cero Papel en curso");
        return actual;
    }

    private void exigirHabilitada() {
        if (!conexion().habilitada() || !configuracion.estaHabilitada()) {
            throw new IntegracionDesactivadaException();
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Map<String, Object> llamar(String endpoint, Map<String, Object> body) {
        return llamar(endpoint, body, Duration.ofSeconds(30));
    }

    private Map<String, Object> llamar(String endpoint, Map<String, Object> body, Duration plazo) {
        exigirHabilitada();
        String llamadaId = java.util.UUID.randomUUID().toString();
        String origen = java.util.Objects.requireNonNullElse(
                org.slf4j.MDC.get(MDC_ORIGEN), "CONSULTA_MANUAL");
        String registro = java.util.Objects.requireNonNullElse(
                org.slf4j.MDC.get(MDC_REGISTRO), "NO_APLICA");
        String operacionId = java.util.Objects.requireNonNullElse(org.slf4j.MDC.get(MDC_OPERACION), llamadaId);
        logger.info("CeroPapel api inicio operacionId={} llamadaId={} endpoint={} origen={} subroganciaLocal={}",
                operacionId, llamadaId, endpoint, origen, registro);
        long inicio = System.nanoTime();
        try {
            var respuesta = clientBuilder.clone().baseUrl(conexion().url()).build().post().uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON).bodyValue(body).retrieve()
                    .toEntity(String.class).block(plazo);
            Map<String, Object> datos = leerRespuesta(endpoint, respuesta.getBody());
            logger.info("CeroPapel api respuesta operacionId={} llamadaId={} endpoint={} origen={} subroganciaLocal={} http={} estado={} codigo={} duracionMs={}",
                    operacionId, llamadaId, endpoint, origen, registro, respuesta.getStatusCode().value(),
                    estadoSeguro(datos), codigoSeguro(datos), duracionMs(inicio));
            registrarTraza(llamadaId, endpoint, estadoSeguro(datos), codigoSeguro(datos),
                    respuesta.getStatusCode().value(), duracionMs(inicio));
            return datos;
        } catch (WebClientResponseException e) {
            int http = e.getStatusCode().value();
            String codigo = codigoHttp(endpoint, e);
            logger.warn("CeroPapel api error operacionId={} llamadaId={} endpoint={} subroganciaLocal={} http={} codigo={} resultado={} duracionMs={}",
                    operacionId, llamadaId, endpoint, registro, http, codigo,
                    llamadaMutante(endpoint) && (http >= 500 || http == 408) ? "INCIERTO" : "ERROR_HTTP", duracionMs(inicio));
            boolean rechazo = http >= 400 && http < 500 && http != 408 && !"SIN_CODIGO".equals(codigo);
            registrarTraza(llamadaId, endpoint, llamadaMutante(endpoint) && !rechazo ? "INCIERTO" : "ERROR_HTTP",
                    codigo, http, duracionMs(inicio));
            String detalle = "Cero Papel respondió HTTP " + http + " (" + codigo + ", referencia " + llamadaId + ").";
            if (ACTIVAR.equals(endpoint)) {
                if (rechazo) {
                    throw new AltaRechazada(detalle);
                }
                throw new AltaNoConfirmada(detalle);
            }
            throw new IllegalStateException(detalle);
        } catch (RuntimeException e) {
            logger.warn("CeroPapel api error operacionId={} llamadaId={} endpoint={} subroganciaLocal={} resultado={} tipo={} duracionMs={}",
                    operacionId, llamadaId, endpoint, registro, llamadaMutante(endpoint) ? "INCIERTO" : "SIN_CONFIRMACION",
                    e.getClass().getSimpleName(), duracionMs(inicio));
            registrarTraza(llamadaId, endpoint, llamadaMutante(endpoint) ? "INCIERTO" : "SIN_CONFIRMACION",
                    null, null, duracionMs(inicio));
            String detalle = "No se obtuvo una respuesta válida de Cero Papel (referencia " + llamadaId + ").";
            if (ACTIVAR.equals(endpoint)) throw new AltaNoConfirmada(detalle);
            throw new IllegalStateException(detalle);
        }
    }

    private boolean llamadaMutante(String endpoint) {
        return ACTIVAR.equals(endpoint) || CANCELAR_TAREA.equals(endpoint) || "reprogramarSubrogancia.php".equals(endpoint);
    }

    private void registrarTraza(String llamada, String etapa, String resultado, String codigo, Integer http, Long duracion) {
        String registro = org.slf4j.MDC.get(MDC_REGISTRO);
        String operacion = org.slf4j.MDC.get(MDC_OPERACION);
        if (registro == null || operacion == null) return;
        String origen = org.slf4j.MDC.get(MDC_ORIGEN);
        events.publishEvent(new TrazabilidadCeroPapelService.Evento(Long.valueOf(registro), Instant.now(), operacion,
                llamada, origen, etapa, resultado, codigo, http, duracion));
    }

    private long duracionMs(long inicio) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio);
    }

    private String codigoHttp(String endpoint, WebClientResponseException error) {
        try {
            return codigoSeguro(leerRespuesta(endpoint, error.getResponseBodyAsString()));
        } catch (RuntimeException e) {
            return "SIN_CODIGO";
        }
    }

    private String codigoSeguro(Map<String, Object> datos) {
        String codigo = texto(datos.get("codigo"));
        return codigo.matches("[A-Z][A-Z_]{2,63}") ? codigo : "SIN_CODIGO";
    }

    private String estadoSeguro(Map<String, Object> datos) {
        String estado = texto(datos.get(ESTADO));
        return switch (estado) {
            case "OK", "ERROR" -> estado;
            default -> "RESPUESTA_INESPERADA";
        };
    }

    static Map<String, Object> leerRespuesta(String endpoint, String respuesta) {
        if (respuesta == null || respuesta.isBlank()) {
            throw new IllegalStateException("CeroPapel " + endpoint + " devolvió una respuesta vacía");
        }
        try {
            Map<String, Object> datos = JSON.readValue(respuesta, new TypeReference<Map<String, Object>>() {});
            if (datos == null) throw new IllegalArgumentException();
            return datos;
        } catch (RuntimeException e) {
            throw new IllegalStateException("CeroPapel " + endpoint + " no devolvió un objeto JSON válido");
        }
    }

    private void verificar(Map<String, Object> respuesta) {
        if (!"OK".equals(respuesta.get(ESTADO))) {
            throw new IllegalStateException("Cero Papel rechazó la operación (" + codigoSeguro(respuesta) + ")");
        }
    }

    private Long numero(Object value) {
        return value == null ? null : Long.valueOf(value.toString());
    }
}
