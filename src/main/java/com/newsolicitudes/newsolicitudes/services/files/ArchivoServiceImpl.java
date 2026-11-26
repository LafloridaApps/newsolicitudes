package com.newsolicitudes.newsolicitudes.services.files;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.newsolicitudes.newsolicitudes.config.DocProperties;
import com.newsolicitudes.newsolicitudes.services.storage.AlmacenamientoDocumentos;

@Service
public class ArchivoServiceImpl implements ArchivoService {

    private final String uploadDir;
    private final AlmacenamientoDocumentos almacenamiento;

    public ArchivoServiceImpl(DocProperties docProperties, AlmacenamientoDocumentos almacenamiento) {
        this.uploadDir = docProperties.getTemplatesPath();
        this.almacenamiento = almacenamiento;
    }

    @Override
    public String guardarArchivo(MultipartFile file) throws IOException {
        String nombre = file.getOriginalFilename();
        if (nombre == null || nombre.isBlank() || nombre.length() > 200
                || nombre.contains("/") || nombre.contains("\\") || nombre.equals(".") || nombre.equals("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nombre de archivo inválido.");
        }
        if (almacenamiento.contingenciaHabilitada()) {
            nombre = UUID.randomUUID() + "-" + nombre;
        }
        try (InputStream entrada = file.getInputStream()) {
            almacenamiento.guardar(Path.of(uploadDir).resolve(nombre), entrada::transferTo);
        } catch (IOException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("No se pudo guardar la plantilla.", e);
        }
        return nombre;
    }

    @Override
    public Path getRutaCompletaArchivo(String nombreGuardado) throws IOException {
        return almacenamiento.leer(Path.of(uploadDir).resolve(nombreGuardado));
    }
}
