package org.carla.javacpp.api;

import java.io.IOException;

public interface IDestroyer extends AutoCloseable {

    boolean destroy();

    default void close() throws IOException {

    }
}
