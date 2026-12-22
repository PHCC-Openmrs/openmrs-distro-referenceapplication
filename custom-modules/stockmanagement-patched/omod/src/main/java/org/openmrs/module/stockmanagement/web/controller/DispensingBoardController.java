package org.openmrs.module.stockmanagement.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.stockmanagement.api.ModuleConstants;
import org.openmrs.module.stockmanagement.api.StockManagementService;
import org.openmrs.module.stockmanagement.api.dao.DispensingBoardQuery;
import org.openmrs.module.stockmanagement.api.dto.DispensingBoardSearch;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Dispensing prescriptions table in one request and one SQL statement, instead of fhir2's
 * {@code Encounter?_query=encountersWithMedicationRequests} (about 1,800 statements a page):
 *
 * <pre>
 * GET /ws/rest/v1/stockmanagement/dispensingboard?status=ACTIVE&amp;date=2026-09-22T00:00:00.000Z
 *     &amp;location=uuid1,uuid2&amp;patientSearchTerm=...&amp;_getpagesoffset=0&amp;_count=10
 * </pre>
 *
 * The parameters are fhir2's: {@code status=ACTIVE} for prescriptions with something left to dispense, any
 * other value for all of them; {@code date} (an optional "ge" prefix is ignored) only counts encounters on
 * or after it. The answer has the shape of fhir2's bundle, cut down to what the table reads, so the
 * Dispensing app parses it unchanged:
 *
 * <pre>
 * { "resourceType": "Bundle", "total": n,
 *   "entry": [ { "resource": { "resourceType": "Encounter", "id", "period": { "start" },
 *                              "subject": { "reference": "Patient/uuid", "display" },
 *                              "location": [ { "location": { "reference", "display" } } ] } },
 *              { "resource": { "resourceType": "MedicationRequest", "id", "status", "intent",
 *                              "extension": [ fulfiller status ], "medicationReference" | "medicationCodeableConcept",
 *                              "subject", "encounter", "requester", "dispenseRequest": { "validityPeriod": { "start" },
 *                              "numberOfRepeatsAllowed", "quantity": { "value" } } } },
 *              { "resource": { "resourceType": "MedicationDispense", "id", "status", "whenHandedOver",
 *                              "performer": [ { "actor" } ], "authorizingPrescription": [ { "reference" } ] } } ] }
 * </pre>
 *
 * The prescription details pane still uses fhir2: it loads one prescription when it is opened.
 */
@Controller("stockmanagement.DispensingBoardController")
@RequestMapping("/rest/" + RestConstants.VERSION_1 + "/" + ModuleConstants.MODULE_ID + "/dispensingboard")
public class DispensingBoardController {

	private static final Log log = LogFactory.getLog(DispensingBoardController.class);

	private static final String FULFILLER_STATUS_EXTENSION = "http://fhir.openmrs.org/ext/medicationrequest/fulfillerstatus";

	private final ObjectMapper objectMapper = new ObjectMapper();

	@RequestMapping(method = RequestMethod.GET)
	public ResponseEntity<String> get(@RequestParam(value = "status", required = false) String status,
	        @RequestParam(value = "date", required = false) String date,
	        @RequestParam(value = "location", required = false) String location,
	        @RequestParam(value = "patientSearchTerm", required = false) String patientSearchTerm,
	        @RequestParam(value = "_getpagesoffset", required = false) Integer startIndex,
	        @RequestParam(value = "_count", required = false) Integer limit) {
		if (!Context.isAuthenticated()) {
			return error(HttpStatus.UNAUTHORIZED, "Not logged in");
		}
		DispensingBoardSearch search = new DispensingBoardSearch();
		search.setActive("ACTIVE".equalsIgnoreCase(StringUtils.trimToEmpty(status)));
		if (StringUtils.isNotBlank(date)) {
			Date from = parseDate(date);
			if (from == null) {
				return error(HttpStatus.BAD_REQUEST, "date is not an ISO date: " + date);
			}
			search.setEncounterDateFrom(from);
		}
		if (StringUtils.isNotBlank(location)) {
			List<String> uuids = new ArrayList<>();
			for (String uuid : StringUtils.split(location, ",")) {
				// fhir2 accepts both "uuid" and "Location/uuid"
				uuid = StringUtils.trimToNull(StringUtils.removeStart(uuid.trim(), "Location/"));
				if (uuid != null) {
					uuids.add(uuid);
				}
			}
			search.setLocationUuids(uuids);
		}
		search.setPatientSearchTerm(patientSearchTerm);
		search.setLocale(Context.getLocale() == null ? "en" : Context.getLocale().getLanguage());
		search.setStartIndex(startIndex == null ? 0 : startIndex);
		search.setLimit(limit == null ? DispensingBoardSearch.DEFAULT_LIMIT : limit);
		try {
			List<Object[]> rows = Context.getService(StockManagementService.class).getDispensingBoardRows(search);
			return json(HttpStatus.OK, toBundle(rows, new Date()).toString());
		}
		catch (APIAuthenticationException e) {
			return error(HttpStatus.FORBIDDEN, e.getMessage());
		}
		catch (Exception e) {
			log.error("Building the dispensing board failed", e);
			return error(HttpStatus.INTERNAL_SERVER_ERROR,
			    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
		}
	}

	ObjectNode toBundle(List<Object[]> rows, Date now) {
		ObjectNode bundle = objectMapper.createObjectNode();
		bundle.put("resourceType", "Bundle");
		bundle.put("type", "searchset");
		long total = 0;
		Map<String, ObjectNode> encounters = new LinkedHashMap<>();
		List<ObjectNode> requests = new ArrayList<>();
		List<ObjectNode> dispenses = new ArrayList<>();
		for (Object[] row : rows) {
			total = number(get(row, "totalCount")).longValue();
			String encounterUuid = string(get(row, "encounterUuid"));
			ObjectNode patient = reference("Patient", string(get(row, "patientUuid")), patientDisplay(row));
			if (!encounters.containsKey(encounterUuid)) {
				ObjectNode encounter = objectMapper.createObjectNode();
				encounter.put("resourceType", "Encounter");
				encounter.put("id", encounterUuid);
				encounter.putObject("period").put("start", format(get(row, "encounterDatetime")));
				encounter.set("subject", patient);
				if (get(row, "locationUuid") != null) {
					encounter.putArray("location").addObject().set("location",
					    reference("Location", string(get(row, "locationUuid")), string(get(row, "locationName"))));
				}
				encounters.put(encounterUuid, encounter);
			}

			ObjectNode request = objectMapper.createObjectNode();
			String orderUuid = string(get(row, "orderUuid"));
			request.put("resourceType", "MedicationRequest");
			request.put("id", orderUuid);
			String fulfillerStatus = string(get(row, "fulfillerStatus"));
			if (fulfillerStatus != null) {
				request.putArray("extension").addObject().put("url", FULFILLER_STATUS_EXTENSION)
				        .put("valueCode", fulfillerStatus);
			}
			request.put("status",
			    requestStatus(fulfillerStatus, date(get(row, "dateActivated")), date(get(row, "dateStopped")),
			        date(get(row, "autoExpireDate")), now));
			request.put("intent", "order");
			if (get(row, "drugUuid") != null) {
				request.set("medicationReference",
				    reference("Medication", string(get(row, "drugUuid")), string(get(row, "drugName"))));
			} else {
				ObjectNode concept = request.putObject("medicationCodeableConcept");
				concept.putArray("coding").addObject().put("code", string(get(row, "conceptUuid")))
				        .put("display", string(get(row, "conceptName")));
				concept.put("text", string(get(row, "drugNonCoded")));
			}
			request.set("subject", patient.deepCopy());
			request.set("encounter", reference("Encounter", encounterUuid, null));
			request.set("requester",
			    reference("Practitioner", string(get(row, "requesterUuid")), string(get(row, "requesterName"))));
			ObjectNode dispenseRequest = request.putObject("dispenseRequest");
			if (get(row, "dateActivated") != null) {
				dispenseRequest.putObject("validityPeriod").put("start", format(get(row, "dateActivated")));
			}
			if (get(row, "numRefills") != null) {
				dispenseRequest.put("numberOfRepeatsAllowed", number(get(row, "numRefills")).intValue());
			}
			if (get(row, "quantity") != null) {
				dispenseRequest.putObject("quantity").put("value", number(get(row, "quantity")).doubleValue());
			}
			requests.add(request);

			String packed = string(get(row, "dispenses"));
			if (StringUtils.isNotEmpty(packed)) {
				for (String item : StringUtils.splitPreserveAllTokens(packed, DispensingBoardQuery.ITEM_SEPARATOR)) {
					String[] fields = Arrays.copyOf(
					    StringUtils.splitPreserveAllTokens(item, DispensingBoardQuery.FIELD_SEPARATOR), 5);
					ObjectNode dispense = objectMapper.createObjectNode();
					dispense.put("resourceType", "MedicationDispense");
					dispense.put("id", fields[0]);
					dispense.put("status", StringUtils.trimToNull(fields[1]));
					String handedOver = format(StringUtils.trimToNull(fields[2]));
					if (handedOver == null) {
						dispense.putNull("whenHandedOver");
					} else {
						dispense.put("whenHandedOver", handedOver);
					}
					if (StringUtils.isNotEmpty(fields[3])) {
						dispense.putArray("performer").addObject().set("actor",
						    reference("Practitioner", fields[3], StringUtils.trimToNull(fields[4])));
					}
					dispense.putArray("authorizingPrescription").addObject()
					        .put("reference", "MedicationRequest/" + orderUuid).put("type", "MedicationRequest");
					dispenses.add(dispense);
				}
			}
		}
		bundle.put("total", total);
		ArrayNode entry = bundle.putArray("entry");
		for (ObjectNode resource : encounters.values()) {
			entry.addObject().set("resource", resource);
		}
		for (ObjectNode resource : requests) {
			entry.addObject().set("resource", resource);
		}
		for (ObjectNode resource : dispenses) {
			entry.addObject().set("resource", resource);
		}
		return bundle;
	}

	/**
	 * fhir2 4.2.0's MedicationRequestStatusTranslator, on the order's own columns: the order is never voided
	 * or a DISCONTINUE order here, the query leaves those out.
	 */
	static String requestStatus(String fulfillerStatus, Date dateActivated, Date dateStopped, Date autoExpireDate,
	        Date now) {
		if ("COMPLETED".equals(fulfillerStatus)) {
			return "completed";
		}
		boolean activated = dateActivated != null && !dateActivated.after(now);
		boolean discontinued = activated && dateStopped != null && !dateStopped.after(now);
		boolean expired = activated && !discontinued && autoExpireDate != null && now.after(autoExpireDate);
		if (activated && !discontinued && !expired) {
			return "active";
		}
		if (!discontinued) {
			return expired ? "stopped" : "unknown";
		}
		return "cancelled";
	}

	/** fhir2's patient display: "full name (identifier type: identifier)". */
	private String patientDisplay(Object[] row) {
		String name = string(get(row, "patientName"));
		String identifier = string(get(row, "identifier"));
		if (identifier == null) {
			return name;
		}
		return (name == null ? "" : name + " ") + "(" + string(get(row, "identifierType")) + ": " + identifier + ")";
	}

	private ObjectNode reference(String type, String uuid, String display) {
		ObjectNode reference = objectMapper.createObjectNode();
		if (uuid != null) {
			reference.put("reference", type + "/" + uuid);
		}
		reference.put("type", type);
		if (display != null) {
			reference.put("display", display);
		}
		return reference;
	}

	private static Object get(Object[] row, String column) {
		return row[DispensingBoardQuery.column(column)];
	}

	private static String string(Object value) {
		return value == null ? null : value.toString();
	}

	private static Number number(Object value) {
		if (value instanceof Number) {
			return (Number) value;
		}
		return value == null ? 0 : Double.valueOf(value.toString());
	}

	private static Date date(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof Date) {
			return (Date) value;
		}
		LocalDateTime local = parseLocal(value.toString());
		return local == null ? null : Date.from(local.atZone(ZoneId.systemDefault()).toInstant());
	}

	/** A database time as ISO 8601 with the server's offset, like fhir2 writes it ("2026-10-27T10:45:06+02:00"). */
	static String format(Object value) {
		Date date = date(value);
		if (date == null) {
			return null;
		}
		return OffsetDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault()).withNano(0)
		        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	/** "2026-10-27 10:45:06" or "2026-10-27 10:45:06.0", as CAST(datetime AS CHAR) gives it. */
	private static LocalDateTime parseLocal(String value) {
		String text = value.trim().replace(' ', 'T');
		int dot = text.indexOf('.');
		if (dot > 0) {
			text = text.substring(0, dot);
		}
		try {
			return LocalDateTime.parse(text);
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}

	/** An ISO date or date-time, with or without an offset; fhir2's "ge" prefix is dropped. */
	static Date parseDate(String value) {
		String text = StringUtils.removeStart(value.trim(), "ge");
		try {
			return Date.from(OffsetDateTime.parse(text).toInstant());
		}
		catch (DateTimeParseException e) {
			// no offset
		}
		try {
			return Date.from(java.time.Instant.parse(text));
		}
		catch (DateTimeParseException e) {
			// not an instant
		}
		try {
			return Date.from(LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant());
		}
		catch (DateTimeParseException e) {
			// not a local date-time
		}
		try {
			return Date.from(java.time.LocalDate.parse(text).atStartOfDay(ZoneId.systemDefault()).toInstant());
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}

	private ResponseEntity<String> json(HttpStatus status, String body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8));
		return new ResponseEntity<>(body, headers, status);
	}

	private ResponseEntity<String> error(HttpStatus status, String message) {
		ObjectNode body = objectMapper.createObjectNode();
		body.putObject("error").put("message", message);
		return json(status, body.toString());
	}
}
