package backend.llegoya.entregas.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "llegoya.comandos.scheduler-habilitado", matchIfMissing = true)
class ReintentoComandosScheduler {
    private final ProcesadorComandosPedidos procesador;

    ReintentoComandosScheduler(ProcesadorComandosPedidos procesador) {
        this.procesador = procesador;
    }

    @Scheduled(fixedDelay = 1000)
    void recuperarPendientes() {
        procesador.recuperarPendientes();
    }
}
