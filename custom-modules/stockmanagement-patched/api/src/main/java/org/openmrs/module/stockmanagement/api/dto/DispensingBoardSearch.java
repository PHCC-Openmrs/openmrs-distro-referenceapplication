package org.openmrs.module.stockmanagement.api.dto;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * What the Dispensing prescriptions table asks for: one page of prescriptions (encounters with drug orders),
 * newest first. Same filters as fhir2's {@code Encounter?_query=encountersWithMedicationRequests}.
 */
public class DispensingBoardSearch {

	public static final int DEFAULT_LIMIT = 10;

	public static final int MAX_LIMIT = 100;

	/** true: only prescriptions with an order still to dispense ("Active" tab); false: any ("All" tab). */
	private boolean active;

	/** Only encounters on or after this time; null = no limit. */
	private Date encounterDateFrom;

	/** Encounter location uuids, any of them; empty = every location. */
	private List<String> locationUuids = new ArrayList<>();

	/** Patient name words (any of them starts a name part) or an identifier; null = everyone. */
	private String patientSearchTerm;

	/** The user's locale, for concept names. */
	private String locale = "en";

	private int startIndex = 0;

	private int limit = DEFAULT_LIMIT;

	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public Date getEncounterDateFrom() {
		return encounterDateFrom;
	}

	public void setEncounterDateFrom(Date encounterDateFrom) {
		this.encounterDateFrom = encounterDateFrom;
	}

	public List<String> getLocationUuids() {
		return locationUuids;
	}

	public void setLocationUuids(List<String> locationUuids) {
		this.locationUuids = locationUuids == null ? new ArrayList<String>() : locationUuids;
	}

	public String getPatientSearchTerm() {
		return patientSearchTerm;
	}

	public void setPatientSearchTerm(String patientSearchTerm) {
		this.patientSearchTerm = patientSearchTerm;
	}

	public String getLocale() {
		return locale;
	}

	public void setLocale(String locale) {
		this.locale = locale == null ? "en" : locale;
	}

	public int getStartIndex() {
		return startIndex;
	}

	public void setStartIndex(int startIndex) {
		this.startIndex = Math.max(0, startIndex);
	}

	public int getLimit() {
		return limit;
	}

	public void setLimit(int limit) {
		this.limit = limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
	}
}
