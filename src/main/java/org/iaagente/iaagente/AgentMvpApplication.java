package org.iaagente.iaagente;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AgentMvpApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentMvpApplication.class, args);
    }
}
