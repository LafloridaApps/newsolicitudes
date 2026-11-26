package com.newsolicitudes.newsolicitudes.controllers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.core.io.Resource;

import com.newsolicitudes.newsolicitudes.config.DocProperties;
import com.newsolicitudes.newsolicitudes.dto.TemplateDto;
import com.newsolicitudes.newsolicitudes.services.storage.AlmacenamientoDocumentos;
import com.newsolicitudes.newsolicitudes.services.templates.TemplateService;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/solicitudes/doc")
@CrossOrigin(origins = "http://localhost:5173")
public class DocController {

    private final TemplateService templateService;

    private final DocProperties docProperties;

    private final AlmacenamientoDocumentos almacenamiento;

    public DocController(TemplateService templateService, DocProperties docProperties, AlmacenamientoDocumentos almacenamiento) {
        this.templateService = templateService;
        this.docProperties = docProperties;
        this.almacenamiento = almacenamiento;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Object> uploadTemplate(
            @RequestParam String nombrePlantilla,
            @RequestParam(required = true) MultipartFile file

    ) throws IOException {

        templateService.upLoadTemplate(file, nombrePlantilla);
        Map<String, String> response = Map.of("message", "Archivo subido correctamente");
        return ResponseEntity.ok().body(response);

    }

    @DeleteMapping("/delete")
    public ResponseEntity<Object> deleteTemplate(@RequestParam Long id) {
        templateService.deleteTemplate(id);
        Map<String, String> response = Map.of("message", "Plantilla eliminada correctamente");
        return ResponseEntity.ok().body(response);
    }

    @GetMapping("/templates")
    public ResponseEntity<List<TemplateDto>> listTemplates() {
        return ResponseEntity.ok().body(templateService.listTemplates());
    }

    @GetMapping("/download/{filename:.+}")
    public ResponseEntity<Resource> getFile(@PathVariable String filename) {
        Path directorio = Paths.get(docProperties.getTemplatesPath()).toAbsolutePath().normalize();
        Path filePath = directorio.resolve(filename).normalize();
        if (!directorio.equals(filePath.getParent())) {
            return ResponseEntity.notFound().build();
        }
        Resource resource;
        try {
            resource = new ByteArrayResource(almacenamiento.leerBytes(filePath));
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }

        String contentType = "application/octet-stream";
        try {
            String detectedType = Files.probeContentType(filePath);
            if (detectedType != null) {
                contentType = detectedType;
            }
        } catch (IOException ignored) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .body(resource);
    }

}
