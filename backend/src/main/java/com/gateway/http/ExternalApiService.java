package com.gateway.http;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class ExternalApiService {

    private final RestClient restClient;

    public ExternalApiService(RestClient.Builder builder) {
        this.restClient = builder.build();
    }

    public <T> ResponseEntity<T> exchange(String url,
                                          HttpMethod method,
                                          HttpEntity<?> request,
                                          Class<T> responseType) {

        return exchange(url, method, request, ParameterizedTypeReference.forType(responseType));
    }

    public <T> ResponseEntity<T> exchange(String url,
                                          HttpMethod method,
                                          HttpEntity<?> request,
                                          ParameterizedTypeReference<T> responseType) {

        RestClient.RequestBodySpec spec = restClient.method(method)
                .uri(url)
                .headers(headers -> headers.addAll(request.getHeaders()));

        if (request.getBody() != null) {
            spec.body(request.getBody());
        }

        return spec.retrieve().toEntity(responseType);
    }
}
