package io.github.frota.pkilocal.feature.demo;

public record DemoRequest(String name, int steps) {

    public DemoRequest {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("demo.validation.name");
        }
        name = name.strip();
        if (steps < 1 || steps > 100) {
            throw new IllegalArgumentException("demo.validation.steps");
        }
    }

}
