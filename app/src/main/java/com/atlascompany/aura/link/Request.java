package com.atlascompany.aura.link;

/** What the computer can ask of the phone. One request, one answer. */
public final class Request {
    public static final int PING = 0, LIST = 1, READ = 2, CREATE = 3, WRITE = 4, FINISH = 5, ABORT = 6,
            MKDIR = 7, RENAME = 8, DELETE = 9, MOVE = 10, HASH = 11, CLIP = 12, ADDRESSES = 13;
    public static final int OK = 0, FAILED = 1;

    private Request() { }
}
