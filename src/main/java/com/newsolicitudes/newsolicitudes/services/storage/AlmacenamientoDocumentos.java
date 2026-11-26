package com.newsolicitudes.newsolicitudes.services.storage;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.services.storage.ColaDocumentosRepository.Archivo;

@Service
public class AlmacenamientoDocumentos {

    @FunctionalInterface
    public interface Escritura {
        void escribir(OutputStream salida) throws Exception;
    }

    private static final Logger logger = LoggerFactory.getLogger(AlmacenamientoDocumentos.class);

    private final ColaDocumentosRepository repository;
    private final boolean contingencia;
    private final Path remoto;
    private final Path cola;
    private final long maximo;
    private final long reserva;

    public AlmacenamientoDocumentos(ColaDocumentosRepository repository,
            @Value("${doc.contingencia.habilitada:false}") boolean contingencia,
            @Value("${doc.contingencia.raiz:/home/desarrollo/rrhh/documentos}") Path remoto,
            @Value("${doc.contingencia.cola:/var/lib/feriados/cola}") Path cola,
            @Value("${doc.contingencia.max-bytes:1073741824}") long maximo,
            @Value("${doc.contingencia.reserva-bytes:1073741824}") long reserva) {
        this.repository = repository;
        this.contingencia = contingencia;
        this.remoto = remoto.toAbsolutePath().normalize();
        this.cola = cola.toAbsolutePath().normalize();
        this.maximo = maximo;
        this.reserva = reserva;
        if (contingencia && (maximo <= 0 || reserva < 0 || this.cola.startsWith(this.remoto))) {
            throw new IllegalArgumentException("Configuración inválida de la cola de documentos");
        }
    }

    public boolean contingenciaHabilitada() {
        return contingencia;
    }

    public synchronized Path leer(Path ruta) throws IOException {
        Path local = leerLocal(ruta);
        return local == null ? leerRemoto(ruta) : local;
    }

    private Path leerLocal(Path ruta) {
        if (!contingencia) {
            return null;
        }
        return repository.buscar(relativa(ruta)).map(archivo -> cola.resolve(archivo.id()))
                .filter(Files::isRegularFile).orElse(null);
    }

    private Path leerRemoto(Path ruta) throws IOException {
        if (!contingencia) {
            return ruta;
        }
        String relativa = relativa(ruta);
        if (!qnapDisponible()) {
            throw noDisponible("El QNAP no está disponible. Intenta descargar más tarde.");
        }
        return remoto.resolve(relativa);
    }

    public byte[] leerBytes(Path ruta) throws IOException {
        try (InputStream entrada = abrir(ruta)) {
            return entrada.readAllBytes();
        }
    }

    private InputStream abrir(Path ruta) throws IOException {
        synchronized (this) {
            Path local = leerLocal(ruta);
            if (local != null) {
                return Files.newInputStream(local);
            }
        }
        return Files.newInputStream(leerRemoto(ruta));
    }

    public synchronized void guardar(Path ruta, Escritura escritura) throws Exception {
        if (!contingencia) {
            Files.createDirectories(ruta.toAbsolutePath().getParent());
            try (OutputStream salida = Files.newOutputStream(ruta)) {
                escritura.escribir(salida);
            }
            return;
        }

        String relativa = relativa(ruta);
        Files.createDirectories(cola);
        String id = UUID.randomUUID().toString();
        Path local = cola.resolve(id);
        try {
            String hash = escribirDuradero(local, escritura);
            repository.registrar(new Archivo(id, relativa, hash));
            limpiarAlRevertir(local);
        } catch (Exception e) {
            Files.deleteIfExists(local);
            throw e;
        }
    }

    private String relativa(Path ruta) {
        Path absoluta = ruta.toAbsolutePath().normalize();
        if (!absoluta.startsWith(remoto) || absoluta.equals(remoto)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ruta de documento inválida.");
        }
        return remoto.relativize(absoluta).toString();
    }

    private String escribirDuradero(Path local, Escritura escritura) throws Exception {
        long disponible = Math.min(maximo - bytesOcupados(), Files.getFileStore(cola).getUsableSpace() - reserva);
        if (disponible <= 0) {
            throw limiteAlcanzado();
        }
        MessageDigest hash = sha256();
        try (FileChannel canal = FileChannel.open(local, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            var salida = new DigestOutputStream(new SalidaLimitada(Channels.newOutputStream(canal), disponible), hash);
            escritura.escribir(salida);
            salida.flush();
            canal.force(true);
        }
        try (FileChannel directorio = FileChannel.open(cola, StandardOpenOption.READ)) {
            directorio.force(true);
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    private long bytesOcupados() throws IOException {
        long total = 0;
        try (Stream<Path> archivos = Files.list(cola)) {
            for (Path archivo : archivos.toList()) {
                total += Files.size(archivo);
            }
        }
        return total;
    }

    private void limpiarAlRevertir(Path local) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int estado) {
                    if (estado == STATUS_ROLLED_BACK) {
                        borrarLocal(local);
                    }
                }
            });
        }
    }

    @Scheduled(fixedDelayString = "${doc.contingencia.intervalo-ms:30000}")
    public void sincronizar() {
        if (!contingencia || !qnapDisponible()) {
            return;
        }
        for (Archivo archivo : repository.pendientes()) {
            try {
                sincronizar(archivo);
            } catch (IOException e) {
                logger.warn("Sincronización de documento pendiente para el siguiente intento");
                return;
            }
        }
    }

    private void sincronizar(Archivo archivo) throws IOException {
        Path local = cola.resolve(archivo.id());
        Path destino = remoto.resolve(archivo.ruta());
        if (Files.exists(local) && !archivo.sha256().equals(hash(local))) {
            registrarConflicto(archivo);
            return;
        }
        if (!Files.exists(destino) && Files.exists(local)) {
            publicar(local, destino, archivo);
        }
        if (Files.exists(destino) && archivo.sha256().equals(hash(destino))) {
            finalizar(archivo, local);
        } else {
            registrarConflicto(archivo);
        }
    }

    private void publicar(Path local, Path destino, Archivo archivo) throws IOException {
        Files.createDirectories(destino.getParent());
        Path temporal = destino.resolveSibling("." + archivo.id() + ".pendiente");
        try {
            Files.copy(local, temporal, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            try (FileChannel canal = FileChannel.open(temporal, StandardOpenOption.WRITE)) {
                canal.force(true);
            }
            if (!archivo.sha256().equals(hash(temporal))) {
                throw new IOException("La copia temporal no coincide con su SHA-256");
            }
            try {
                Files.move(temporal, destino);
            } catch (FileAlreadyExistsException e) {
                // El destino se verifica después de intentar publicarlo.
            }
        } finally {
            Files.deleteIfExists(temporal);
        }
    }

    private synchronized void finalizar(Archivo archivo, Path local) throws IOException {
        Files.deleteIfExists(local);
        repository.finalizar(archivo.id());
    }

    private void registrarConflicto(Archivo archivo) {
        repository.marcarConflicto(archivo.id());
        logger.warn("Conflicto de almacenamiento QNAP para la entrada {}", archivo.id());
    }

    private boolean qnapDisponible() {
        try {
            return Files.getFileStore(remoto).type().equalsIgnoreCase("cifs");
        } catch (IOException e) {
            return false;
        }
    }

    private void borrarLocal(Path local) {
        try {
            Files.deleteIfExists(local);
        } catch (IOException e) {
            logger.warn("No se pudo liberar un archivo revertido de la cola");
        }
    }

    private static String hash(Path archivo) throws IOException {
        try (InputStream entrada = Files.newInputStream(archivo);
                var digest = new java.security.DigestInputStream(entrada, sha256())) {
            digest.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(digest.getMessageDigest().digest());
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseStatusException limiteAlcanzado() {
        logger.warn("Cola de documentos llena o reserva de disco alcanzada");
        return noDisponible("Sin espacio en la cola de documentos. Intenta cargar más tarde.");
    }

    private static ResponseStatusException noDisponible(String mensaje) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, mensaje);
    }

    private static final class SalidaLimitada extends FilterOutputStream {
        private long restante;

        private SalidaLimitada(OutputStream salida, long restante) {
            super(salida);
            this.restante = restante;
        }

        @Override
        public void write(int valor) throws IOException {
            verificar(1);
            out.write(valor);
        }

        @Override
        public void write(byte[] datos, int inicio, int cantidad) throws IOException {
            verificar(cantidad);
            out.write(datos, inicio, cantidad);
        }

        @Override
        public void close() throws IOException {
            flush();
        }

        private void verificar(int cantidad) {
            if (cantidad > restante) {
                throw limiteAlcanzado();
            }
            restante -= cantidad;
        }
    }
}
