package com.dhanprahari.simulator.control;

import com.dhanprahari.simulator.control.SimulatorEngine.Settings;
import com.dhanprahari.simulator.control.SimulatorEngine.Status;
import com.dhanprahari.simulator.scenario.Scenario;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Start/stop/inspect the simulator: {@code POST /simulator/start {"tps":50,"scenario":"BANK_OUTAGE"}}. */
@RestController
@RequestMapping("/simulator")
public class SimulatorController {

    private static final int MAX_TPS = 5_000;

    private final SimulatorEngine engine;

    public SimulatorController(SimulatorEngine engine) {
        this.engine = engine;
    }

    @PostMapping("/start")
    public Status start(@RequestBody StartRequest request) {
        if (request.tps() < 1 || request.tps() > MAX_TPS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tps must be 1.." + MAX_TPS);
        }
        double duplicateRate = request.duplicateRate() == null ? 0.0 : request.duplicateRate();
        if (duplicateRate < 0 || duplicateRate > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "duplicateRate must be 0..1");
        }
        Scenario scenario = request.scenario() == null ? Scenario.NORMAL : request.scenario();
        engine.start(new Settings(request.tps(), scenario, duplicateRate));
        return engine.status();
    }

    @PostMapping("/stop")
    public Status stop() {
        engine.stop();
        return engine.status();
    }

    @GetMapping("/status")
    public Status status() {
        return engine.status();
    }

    public record StartRequest(int tps, Scenario scenario, Double duplicateRate) {
    }
}
