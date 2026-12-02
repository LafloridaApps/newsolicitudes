package com.newsolicitudes.newsolicitudes.services.firma;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.newsolicitudes.newsolicitudes.config.ApiProperties;
import com.newsolicitudes.newsolicitudes.dto.PdfDto;
import com.newsolicitudes.newsolicitudes.exceptions.DocumentException;

@Service
public class FirmaServiceImpl implements FirmaService {

    private final RestClient restClient;

    private final ApiProperties apiProperties;

    private static final Logger logger = LoggerFactory.getLogger(FirmaServiceImpl.class);


    public FirmaServiceImpl(RestClient restClient, ApiProperties apiProperties) {
        this.restClient = restClient;
        this.apiProperties = apiProperties;
    }

    @Override
    public String firmarPdf(PdfDto pdfDto) {

        String apiUrl = apiProperties.getFirmaUrl();
        String url = apiProperties.getPdfUrl();
        logger.debug("Rut {}", pdfDto.getRutDirector());


        try {

            ResponseEntity<String> response = restClient.post()
                    .uri(apiUrl)
                    .accept(MediaType.TEXT_PLAIN, MediaType.APPLICATION_JSON,
                            MediaType.valueOf("application/*+json"), MediaType.ALL)
                    .body(pdfDto)
                    .retrieve()
                    .toEntity(String.class);

            if (response.getStatusCode().is2xxSuccessful()) {
                String responseString = response.getBody();

                return url + responseString;
            } else {
                throw new DocumentException("No se puede firmar el docuemnto pdf");
            }

        } catch (Exception e) {
            throw new DocumentException("No se puede conectar con la Api externa");
        }

    }

}
