package com.oblivion.os.xserver;

public interface XLock extends AutoCloseable {
    @Override
    void close();
}
