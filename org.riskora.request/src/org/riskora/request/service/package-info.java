/**
 * Serviços de fachada do orquestrador, consumidos cross-bundle.
 *
 * {@code OrchestratorService.get()} (singleton, padrão do fork — ver
 * EntitlementService) expõe p.ex. getAvailableActions(request) para a UI
 * renderizar os botões de "ações de saída" a partir da config.
 */
package org.riskora.request.service;
