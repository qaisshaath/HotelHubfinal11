package com.hotelhub;
public final class AcceptanceRunnerMain {
    private AcceptanceRunnerMain() {}
    public static void main(String[] args) throws Exception { int failures = AcceptanceRunner.runAll(); if (failures > 0) System.exit(1); }
}
