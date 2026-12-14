package org.riskora.request.spi;

import java.util.Properties;

/**
 * Optional SPI for orchestrator notifications. The engine resolves recipients, subject and
 * body and, if an implementation is registered as an OSGi service (e.g. a host platform
 * with its own messaging stack: e-mail, SMS, chat, queueing), delegates delivery to it via
 * {@code Service.locator()}. Without an implementation the engine falls back to
 * <b>iDempiere's native e-mail</b> ({@code MClient.sendEMail}), so the plugin works
 * standalone.
 *
 * <p><b>Transaction:</b> called <i>after the commit</i> of the action (via
 * {@code Trx.afterCommit}) with {@code trxName=null}, so the action's transaction is never
 * held during network I/O. The implementation uses its own transaction or autocommit.
 *
 * @see RequestNotification
 */
public interface IRequestNotifier {

    /**
     * Sends the notification to the recipients resolved by the engine.
     *
     * @param n       what to notify (request, recipients, subject, body)
     * @param ctx     session context
     * @param trxName transaction (normally {@code null}: runs after commit)
     * @return number of recipients actually notified
     */
    int notify(RequestNotification n, Properties ctx, String trxName);
}
