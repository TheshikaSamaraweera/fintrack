package com.fintrack.accounts;

/** What month close does with a positive balance (SPEC §4.9). */
public enum LeftoverPolicy { CARRY_FORWARD, SWEEP_TO_POOL, SWEEP_TO_ACCOUNT, SWEEP_TO_GOAL }
