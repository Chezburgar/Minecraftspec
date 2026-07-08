package dev.speccam.util;

/**
 * Easing functions applied per path segment. Input and output are in [0, 1].
 */
public enum Easing {
    LINEAR {
        @Override
        public double apply(double t) {
            return t;
        }
    },
    EASE_IN {
        @Override
        public double apply(double t) {
            return t * t;
        }
    },
    EASE_OUT {
        @Override
        public double apply(double t) {
            return 1.0 - (1.0 - t) * (1.0 - t);
        }
    },
    EASE_IN_OUT {
        @Override
        public double apply(double t) {
            return t * t * (3.0 - 2.0 * t);
        }
    },
    SMOOTH {
        @Override
        public double apply(double t) {
            return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
        }
    };

    public abstract double apply(double t);

    public static Easing fromString(String name) {
        if (name == null) return EASE_IN_OUT;
        try {
            return valueOf(name.trim().toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return EASE_IN_OUT;
        }
    }
}
