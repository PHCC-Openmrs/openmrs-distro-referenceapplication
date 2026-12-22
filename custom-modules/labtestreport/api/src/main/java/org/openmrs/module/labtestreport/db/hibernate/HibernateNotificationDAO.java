package org.openmrs.module.labtestreport.db.hibernate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.hibernate.Query;
import org.openmrs.User;
import org.openmrs.api.db.DAOException;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.openmrs.module.labtestreport.db.NotificationDAO;
import org.openmrs.notification.Alert;

public class HibernateNotificationDAO implements NotificationDAO {

	private DbSessionFactory sessionFactory;

	public void setSessionFactory(DbSessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	/**
	 * Every caller passes a whole marker ("[n:TYPE:key]") or its start ("[n:TYPE:key:"), so a prefix
	 * match on notif_key (the marker MariaDB extracts from text, see liquibase.xml) is an index seek.
	 * LIKE wildcards are escaped: an unescaped "_" (as in STOCK_CHANGE) would end the index range early.
	 */
	@Override
	@SuppressWarnings("unchecked")
	public List<Alert> getAlertsContaining(String marker) throws DAOException {
		// {a.*} expands to the columns core's Alert mapping knows, so notif_key is never read
		return sessionFactory.getCurrentSession()
		        .createSQLQuery("select {a.*} from notification_alert a where a.notif_key like :marker"
		                + " order by a.alert_id desc")
		        .addEntity("a", Alert.class).setParameter("marker", escapeLike(marker) + "%").list();
	}

	private static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<Alert> getUnreadAlertsFor(User user, Collection<String> locationUuids, Integer limit)
	        throws DAOException {
		// the alert's own alertRead is what core sets once a satisfiedByAny alert is read by anyone
		StringBuilder hql = new StringBuilder(
		        "select a from Alert a join a.recipients r where r.recipient = :user and r.alertRead = false"
		                + " and a.alertRead = false and (a.dateToExpire is null or a.dateToExpire > :now)");
		List<String> locationMarkers = new ArrayList<>();
		if (locationUuids != null) {
			hql.append(" and (a.text not like '%[loc:%'");
			for (String uuid : locationUuids) {
				hql.append(" or a.text like :loc").append(locationMarkers.size());
				locationMarkers.add("%[loc:" + uuid + "]%");
			}
			hql.append(")");
		}
		hql.append(" order by a.alertId desc");

		Query query = sessionFactory.getCurrentSession().createQuery(hql.toString()).setParameter("user", user)
		        .setParameter("now", new Date());
		for (int i = 0; i < locationMarkers.size(); i++) {
			query.setParameter("loc" + i, locationMarkers.get(i));
		}
		if (limit != null) {
			query.setMaxResults(limit);
		}
		return query.list();
	}

	@Override
	public Object[] getActiveQueueEntry(String queueEntryUuid) throws DAOException {
		return (Object[]) sessionFactory.getCurrentSession()
		        .createSQLQuery("select p.uuid as patient_uuid, q.name as queue_name, q.location_id, pr.person_id, qe.creator,"
		                + " cf.name as coming_from_name"
		                + " from queue_entry qe"
		                + " join queue q on q.queue_id = qe.queue_id"
		                + " join person p on p.person_id = qe.patient_id"
		                + " left join provider pr on pr.provider_id = qe.provider_waiting_for"
		                + " left join queue cf on cf.queue_id = qe.queue_coming_from"
		                + " where qe.uuid = :uuid and qe.voided = 0 and qe.ended_at is null")
		        .setParameter("uuid", queueEntryUuid).uniqueResult();
	}

	@Override
	public Object[] getStockOperation(String stockOperationUuid) throws DAOException {
		return (Object[]) sessionFactory.getCurrentSession()
		        .createSQLQuery("select so.status, so.operation_number, t.name as operation_type_name, so.at_location_id, so.operation_type_id,"
		                + " so.submitted_by, so.creator, so.changed_by, so.approval_required, so.submitted_date,"
		                + " so.reject_reason, so.return_reason"
		                + " from stockmgmt_stock_operation so"
		                + " join stockmgmt_stock_operation_type t on t.stock_operation_type_id = so.operation_type_id"
		                + " where so.uuid = :uuid and so.voided = 0")
		        .setParameter("uuid", stockOperationUuid).uniqueResult();
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<Object[]> getStockRoleScopes(Integer locationId, Integer operationTypeId) throws DAOException {
		return sessionFactory.getCurrentSession()
		        .createSQLQuery("select distinct s.user_id, s.role"
		                + " from stockmgmt_user_role_scope s"
		                + " join stockmgmt_user_role_scope_location sl on sl.user_role_scope_id = s.user_role_scope_id"
		                + "   and sl.voided = 0"
		                + " where s.voided = 0 and s.enabled = 1"
		                + " and (s.is_permanent = 1 or (s.active_from <= now() and s.active_to >= now()))"
		                + " and (sl.location_id = :locationId or (sl.enable_descendants = 1 and exists ("
		                + "   select 1 from stockmgmt_location_tree lt"
		                + "   where lt.parent_location_id = sl.location_id and lt.child_location_id = :locationId)))"
		                + " and (not exists (select 1 from stockmgmt_user_role_scope_operation_type ot"
		                + "   where ot.user_role_scope_id = s.user_role_scope_id and ot.voided = 0)"
		                + "  or exists (select 1 from stockmgmt_user_role_scope_operation_type ot"
		                + "   where ot.user_role_scope_id = s.user_role_scope_id and ot.voided = 0"
		                + "   and ot.operation_type_id = :operationTypeId))")
		        .setParameter("locationId", locationId).setParameter("operationTypeId", operationTypeId).list();
	}

	@Override
	public Object[] getStockItemTransaction(String stockItemTransactionUuid) throws DAOException {
		return (Object[]) sessionFactory.getCurrentSession()
		        .createSQLQuery("select t.stock_item_transaction_id, so.uuid as operation_uuid, p.location_id"
		                + " from stockmgmt_stock_item_transaction t"
		                + " join stockmgmt_stock_operation so on so.stock_operation_id = t.stock_operation_id"
		                + " join stockmgmt_party p on p.party_id = t.party_id"
		                + " where t.uuid = :uuid and p.location_id is not null")
		        .setParameter("uuid", stockItemTransactionUuid).uniqueResult();
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<Object[]> getStockItemTransactions(String stockOperationUuid, Integer locationId,
	        Integer afterTransactionId) throws DAOException {
		return sessionFactory.getCurrentSession()
		        .createSQLQuery("select t.stock_item_transaction_id, coalesce(si.common_name, d.name, cn.name) as item_name,"
		                + " t.quantity, ucn.name as uom_name, t.patient_id, t.creator"
		                + " from stockmgmt_stock_item_transaction t"
		                + " join stockmgmt_stock_operation so on so.stock_operation_id = t.stock_operation_id"
		                + " join stockmgmt_party p on p.party_id = t.party_id"
		                + " join stockmgmt_stock_item si on si.stock_item_id = t.stock_item_id"
		                + " left join drug d on d.drug_id = si.drug_id"
		                + " left join concept_name cn on cn.concept_id = si.concept_id and cn.locale = 'en'"
		                + "   and cn.locale_preferred = 1 and cn.voided = 0"
		                + " left join stockmgmt_stock_item_packaging_uom u"
		                + "   on u.stock_item_packaging_uom_id = t.stock_item_packaging_uom_id"
		                + " left join concept_name ucn on ucn.concept_id = u.packaging_uom_id and ucn.locale = 'en'"
		                + "   and ucn.locale_preferred = 1 and ucn.voided = 0"
		                + " where so.uuid = :operationUuid and p.location_id = :locationId"
		                + " and t.stock_item_transaction_id > :after"
		                + " order by t.stock_item_transaction_id")
		        .setParameter("operationUuid", stockOperationUuid).setParameter("locationId", locationId)
		        .setParameter("after", afterTransactionId).list();
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<Integer> getStockUserIds(Integer locationId) throws DAOException {
		List<Number> ids = sessionFactory.getCurrentSession()
		        .createSQLQuery("select distinct s.user_id"
		                + " from stockmgmt_user_role_scope s"
		                + " join stockmgmt_user_role_scope_location sl on sl.user_role_scope_id = s.user_role_scope_id"
		                + "   and sl.voided = 0"
		                + " where s.voided = 0 and s.enabled = 1"
		                + " and (s.is_permanent = 1 or (s.active_from <= now() and s.active_to >= now()))"
		                + " and (sl.location_id = :locationId or (sl.enable_descendants = 1 and exists ("
		                + "   select 1 from stockmgmt_location_tree lt"
		                + "   where lt.parent_location_id = sl.location_id and lt.child_location_id = :locationId)))")
		        .setParameter("locationId", locationId).list();
		List<Integer> result = new ArrayList<>();
		for (Number id : ids) {
			result.add(id.intValue());
		}
		return result;
	}
}
