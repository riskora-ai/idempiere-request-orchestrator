/**
 * Pontos de extensão (SPI) para o cliente plugar comportamento específico
 * sem tocar o motor neutro.
 *
 * Ex.: {@code ISatelliteDocGenerator} — o efeito GENERATE_DOC resolve um
 * gerador por chave (ex.: "RNC", que é dev interno do Udiaço). O motor
 * neutro não conhece RNC; o cliente registra seu gerador aqui.
 */
package org.riskora.request.spi;
