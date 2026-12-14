/**
 * Extension points (SPI) that let a host platform plug in specific behavior without
 * changing the engine. Implementations are registered as OSGi services and located via
 * {@code Service.locator()}; the highest {@code service.ranking} wins, so a host platform can
 * override a default implementation. Every SPI is optional: without an implementation the
 * engine uses its built-in fallback.
 *
 * <ul>
 *   <li>{@link org.riskora.request.spi.IRequestExpressionEvaluator}: trigger conditions and
 *       expression field mappings.</li>
 *   <li>{@link org.riskora.request.spi.IRequestGuard}: custom VALIDATE rules.</li>
 *   <li>{@link org.riskora.request.spi.IRequestNotifier}: notification delivery.</li>
 *   <li>{@link org.riskora.request.spi.IRequestAIChooser}: AI choice (assignment and
 *       classification).</li>
 *   <li>{@link org.riskora.request.spi.IRequestLLM}: LLM provider used by the AI choice.</li>
 * </ul>
 */
package org.riskora.request.spi;
