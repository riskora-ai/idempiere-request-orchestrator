/**
 * Orchestrator engine: interprets the declarative request ruleset at runtime.
 *
 * <p>{@code OrchestratorEngine} (stateful, one instance per operation with ctx/trx)
 * resolves the applicable transition, runs the guards (VALIDATE effects), applies
 * the effects in sequence and records the action in R_RequestUpdate.
 */
package org.riskora.request.engine;
