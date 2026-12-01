
package com.devsecops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class NumericController {

    private static final Logger logger =
            LoggerFactory.getLogger(NumericController.class);

    private final RestTemplate restTemplate;

    @Value("${node.service.base-url:http://node-service:5000/plusone}")
    private String baseURL;

    public NumericController(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    @GetMapping("/")
    public String welcome() {
        return "Kubernetes DevSecOps";
    }

    @GetMapping("/compare/{value}")
    public String compareToFifty(@PathVariable int value) {
        return value > 50
                ? "Greater than 50"
                : "Smaller than or equal to 50";
    }

    @GetMapping("/increment/{value}")
    public int increment(@PathVariable int value) {
        String url = baseURL + "/" + value;
        logger.info("Calling Node.js service: {}", url);
        try {
            ResponseEntity<String> responseEntity =
                    restTemplate.getForEntity(url, String.class);
            String response = responseEntity.getBody();
            if (response == null) {
                throw new IllegalStateException(
                        "Node service returned an empty response");
            }
            int result = Integer.parseInt(response.trim());
            logger.info("Node service response: {}", result);
            return result;
        } catch (Exception exception) {
            logger.error("Node.js service communication failed",
                    exception);
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Node.js service communication failed",
                    exception);
        }
    }

    // Duplicate block #1
    @GetMapping("/validate1/{value}")
    public String validateOne(@PathVariable int value) {

    if (value < 0) {
        return "Negative";
    }

    if (value == 0) {
        return "Zero";
    }

    if (value > 100) {
        return "Large";
    }

    return "Valid";
  }
    // Duplicate block #2

    @GetMapping("/validate2/{value}")
    public String validateTwo(@PathVariable int value) {

    if (value < 0) {
        return "Negative";
    }

    if (value == 0) {
        return "Zero";
    }

    if (value > 100) {
        return "Large";
    }

    return "Valid";
    }
}
