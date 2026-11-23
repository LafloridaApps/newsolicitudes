package com.newsolicitudes.newsolicitudes.services.notificacion;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Service
@ConditionalOnProperty(name = "app.notificaciones.reales", havingValue = "false", matchIfMissing = true)
public class NotificacionGhostServiceImpl implements NotificacionService {

    private static final Logger logger = LoggerFactory.getLogger(NotificacionGhostServiceImpl.class);

    @Override
    public void enviarNotificacion(String to, String subject, String templateName, Map<String, Object> templateModel) {
        logger.info("Correo simulado (Ghost): no se realiza envío real");
       
    }

}
