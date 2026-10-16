/**
 * Motor do orquestrador: interpreta o ruleset declarativo em runtime.
 *
 * {@code OrchestratorEngine} (stateful, instanciado com ctx/trx por operação)
 * resolve a transição aplicável, roda os guards (efeitos VALIDATE), aplica os
 * efeitos em ordem e loga em R_RequestAction / R_RequestUpdate. Substitui a
 * pilha de processos "executar comando" por UM interpretador.
 */
package org.riskora.request.engine;
