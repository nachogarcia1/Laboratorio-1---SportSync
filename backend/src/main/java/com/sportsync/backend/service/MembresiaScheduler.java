package com.sportsync.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Cada hora pasa a NO_SOCIO a quienes tienen la membresía vencida (hora de Argentina). */
@Component
public class MembresiaScheduler {

    private static final Logger log = LoggerFactory.getLogger(MembresiaScheduler.class);

    private final MembresiaService membresias;

    public MembresiaScheduler(MembresiaService membresias) {
        this.membresias = membresias;
    }

    @Scheduled(cron = "0 5 * * * *", zone = "America/Argentina/Buenos_Aires")
    public void vencerMembresias() {
        int n = membresias.vencerVencidas();
        if (n > 0) log.info("Se vencieron {} membresía(s): los usuarios pasaron a NO_SOCIO.", n);
    }
}
