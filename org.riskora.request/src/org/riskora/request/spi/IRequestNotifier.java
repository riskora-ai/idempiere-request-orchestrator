package org.riskora.request.spi;

import java.util.Properties;

/**
 * SPI opcional de notificação do orquestrador — mantém o bundle
 * {@code org.riskora.request} NEUTRO. O motor resolve destinatários + assunto +
 * corpo e, se existir uma impl registrada como serviço OSGi (ex.: em
 * {@code org.riskora.base}, com a stack de mensageria {@code EvalMessagingService}
 * — e-mail/SMS/WhatsApp + fila/bilhetagem), delega a ela via
 * {@code Service.locator()}. Sem impl, o motor cai no <b>e-mail nativo do
 * iDempiere</b> ({@code MClient.sendEMail}), então o bundle funciona standalone.
 *
 * <p><b>Transação:</b> é chamado <i>após o commit</i> da ação (via
 * {@code Trx.afterCommit}) com {@code trxName=null} — nunca segura a trx da ação
 * durante o envio (lição do freeze por lock+rede). A impl usa sua própria
 * trx/autocommit.
 *
 * @see RequestNotification
 */
public interface IRequestNotifier {

    /**
     * Envia a notificação pros destinatários resolvidos pelo motor.
     *
     * @param n       o que notificar (solicitação, destinatários, assunto, corpo)
     * @param ctx     contexto da sessão
     * @param trxName trx (normalmente {@code null} — roda após o commit)
     * @return quantos destinatários foram efetivamente notificados
     */
    int notify(RequestNotification n, Properties ctx, String trxName);
}
