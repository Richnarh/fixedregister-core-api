package com.fixedregister.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@ConfigurationProperties(prefix = "public.routes")
public class RouteConfig {
    private List<String> simple = new ArrayList<>();
    private List<String> regex = new ArrayList<>();
    private Map<String, List<String>> methods;

    public List<String> getSimple() {
        return simple;
    }

    public void setSimple(List<String> simple) {
        this.simple = simple;
    }

    public List<String> getRegex() {
        return regex;
    }

    public void setRegex(List<String> regex) {
        this.regex = regex;
    }

    public Map<String, List<String>> getMethods() {
        return methods;
    }

    public void setMethods(Map<String, List<String>> methods) {
        this.methods = methods;
    }
}
