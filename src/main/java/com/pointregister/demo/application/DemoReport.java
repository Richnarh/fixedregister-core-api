package com.pointregister.demo.application;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What went wrong while the demo was made: each step a service refused and each part that failed part way. The demo
 * carries on past them (each part is made once and the log says why), so this is how the seeding smoke test sees them.
 */
final class DemoReport {
    private static final List<String> PROBLEMS = new CopyOnWriteArrayList<>();

    private DemoReport() {
    }

    static void refused(String organisation, String what, RuntimeException e) {
        PROBLEMS.add(organisation + ": a " + what + " was refused: " + describe(e));
    }

    static void failed(String part, RuntimeException e) {
        PROBLEMS.add(part + " failed: " + describe(e));
    }

    static List<String> problems() {
        return List.copyOf(PROBLEMS);
    }

    static void clear() {
        PROBLEMS.clear();
    }

    private static String describe(RuntimeException e) {
        if (e instanceof com.pointregister.exception.ApiError api) return api.getDetails() + " " + api.getMessage();
        return e.getClass().getSimpleName() + " " + e.getMessage();
    }
}
