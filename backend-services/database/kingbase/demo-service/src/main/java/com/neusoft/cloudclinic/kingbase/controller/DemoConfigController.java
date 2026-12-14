package com.neusoft.cloudclinic.kingbase.controller;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands the browser page the configured demo write token so an operator can override
 * KINGBASE_DEMO_WRITE_TOKEN without editing the static HTML. Cross-origin scripts cannot read this
 * response (no CORS headers), which keeps the drive-by write protection meaningful.
 */
@RestController
@RequestMapping("/api/kingbase")
public class DemoConfigController {

    private final String writeToken;

    public DemoConfigController(@Value("${cloudclinic.demo.write-token:kingbase-demo}") String writeToken) {
        this.writeToken = writeToken;
    }

    @GetMapping("/demo-config")
    public Map<String, String> demoConfig() {
        return Map.of("writeToken", writeToken);
    }
}
