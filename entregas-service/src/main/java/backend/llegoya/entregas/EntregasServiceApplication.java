package backend.llegoya.entregas;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class EntregasServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(EntregasServiceApplication.class, args);
    }
}
