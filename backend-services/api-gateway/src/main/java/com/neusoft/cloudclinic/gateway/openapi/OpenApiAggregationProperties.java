package com.neusoft.cloudclinic.gateway.openapi;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.openapi")
public class OpenApiAggregationProperties {

    private boolean enabled = false;
    private List<ServiceDoc> services = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<ServiceDoc> getServices() {
        return services;
    }

    public void setServices(List<ServiceDoc> services) {
        this.services = services;
    }

    public static class ServiceDoc {

        private String name;
        private String displayName;
        private String url;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }
    }
}
