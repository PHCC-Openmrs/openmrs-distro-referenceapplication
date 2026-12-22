package org.openmrs.module.labtestreport.db;

import java.util.Collection;
import java.util.List;

import org.openmrs.User;
import org.openmrs.api.db.DAOException;
import org.openmrs.notification.Alert;

/**
 * Database access object backing {@link org.openmrs.module.labtestreport.NotificationService}.
 * Queue and stock management rows are read with plain SQL so this module needs neither module on
 * its classpath.
 */
public interface NotificationDAO {

	/**
	 * @param marker an alert's whole marker ("[n:TYPE:key]", or legacy "[order:uuid]") or its start
	 *            ("[n:TYPE:key-prefix")
	 * @return every alert (read, unread or expired) whose marker starts with it, newest first
	 */
	List<Alert> getAlertsContaining(String marker) throws DAOException;

	/**
	 * Core's AlertService.getAlertsByUser can't be used: in 2.8 it checks "unread" on a second join
	 * of the recipients, so an alert comes back once per recipient who hasn't read it, and still
	 * shows for a user who has read it while anyone else hasn't.
	 *
	 * The location filter runs in the query: a user collects thousands of unread alerts across
	 * locations, and loading them all to filter in Java made each notifications poll take seconds.
	 *
	 * @param locationUuids only alerts whose [loc:...] marker names one of these locations, plus
	 *            alerts that carry no location; null for no location filter
	 * @param limit at most this many, newest first; null for all
	 * @return the unexpired alerts the user is a recipient of and has not read, each once, newest
	 *         first
	 */
	List<Alert> getUnreadAlertsFor(User user, Collection<String> locationUuids, Integer limit) throws DAOException;

	/**
	 * @return {patient uuid, queue name, queue location id, provider waiting for's person id,
	 *         creator user id, name of the queue the patient came from}, or null if the entry does
	 *         not exist, is voided or has already ended
	 */
	Object[] getActiveQueueEntry(String queueEntryUuid) throws DAOException;

	/**
	 * @return {status, operation number, operation type name, at location id, operation type id,
	 *         submitted by user id, creator user id, changed by user id, approval required, submitted
	 *         date, reject reason, return reason}, or null if the operation does not exist or is
	 *         voided
	 */
	Object[] getStockOperation(String stockOperationUuid) throws DAOException;

	/**
	 * @return {user id, role name} for every enabled, currently active stock management role scope
	 *         that covers the location (directly, or through a parent scoped with descendants) and
	 *         the operation type (scopes that list no operation types cover all of them)
	 */
	List<Object[]> getStockRoleScopes(Integer locationId, Integer operationTypeId) throws DAOException;

	/**
	 * @return {transaction id, stock operation uuid, location id}, or null if the transaction does not
	 *         exist or belongs to no operation or location
	 */
	Object[] getStockItemTransaction(String stockItemTransactionUuid) throws DAOException;

	/**
	 * @return {transaction id, item name, quantity (in the transaction's packaging unit), packaging
	 *         unit name, patient id, creator user id} for every transaction of the operation at the
	 *         location with an id above {@code afterTransactionId}, oldest first
	 */
	List<Object[]> getStockItemTransactions(String stockOperationUuid, Integer locationId, Integer afterTransactionId)
	        throws DAOException;

	/**
	 * @return ids of the users with an enabled, currently active stock management role scope (of any
	 *         role or operation type) that covers the location, directly or through a parent scoped with
	 *         descendants
	 */
	List<Integer> getStockUserIds(Integer locationId) throws DAOException;
}
