package com.winx.tools;

/** A tool that can work while the window of OptiCore is closed. */
public interface ResidentTool extends Tool {

    /** At the start of the program: goes on working if the user left it on. */
    void begin();
}
