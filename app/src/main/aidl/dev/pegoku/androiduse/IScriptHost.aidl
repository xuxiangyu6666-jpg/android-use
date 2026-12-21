package dev.pegoku.androiduse;

// Private to one reviewed shell invocation. No socket or files on shared storage.
interface IScriptHost {
    boolean active();
    String invoke(in String[] argv);
}
