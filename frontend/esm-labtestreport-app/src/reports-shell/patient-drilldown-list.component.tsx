import React from 'react';
import { useTranslation } from 'react-i18next';
import { InlineLoading } from '@carbon/react';
import { navigate } from '@openmrs/esm-framework';
import type { PatientRow } from '../disease-summary/disease-summary.resource';
import pageStyles from './reports-page.scss';

interface PatientDrilldownListProps {
  patients: PatientRow[];
  isLoading: boolean;
}

/**
 * The patients behind a clicked report count. Each patient is listed once, with the number of records they
 * contribute, so the Records column adds up to the number that was clicked.
 */
export default function PatientDrilldownList({ patients, isLoading }: PatientDrilldownListProps) {
  const { t } = useTranslation();

  if (isLoading) {
    return <InlineLoading description={t('loadingPatients', 'Loading patients...')} />;
  }
  if (patients.length === 0) {
    return <p>{t('noPatientsForSelection', 'No patients found for this selection.')}</p>;
  }

  const recordTotal = patients.reduce((sum, patient) => sum + patient.recordCount, 0);

  return (
    <>
      {recordTotal !== patients.length && (
        <p>
          {t('drilldownPatientCount', '{{count}} patients', { count: patients.length })},{' '}
          {t('drilldownRecordCount', '{{count}} records', { count: recordTotal })}
        </p>
      )}
      <div className={pageStyles.tableContainer}>
        <table className={pageStyles.dataTable}>
          <thead>
            <tr>
              <th className="left">{t('name', 'Name')}</th>
              <th className="left">{t('identifier', 'Identifier')}</th>
              <th className="left">{t('sex', 'Sex')}</th>
              <th className="left">{t('nationalId', 'National ID')}</th>
              <th className="left">{t('phoneNumber', 'Phone Number')}</th>
              <th>{t('records', 'Records')}</th>
            </tr>
          </thead>
          <tbody>
            {patients.map((patient) => (
              <tr
                key={patient.patientId}
                className={pageStyles.clickableRow}
                onClick={() => navigate({ to: `\${openmrsSpaBase}/patient/${patient.patientUuid}/chart/visits` })}
              >
                <td className="left">
                  {[patient.givenName, patient.middleName, patient.familyName].filter(Boolean).join(' ')}
                </td>
                <td className="left">{patient.identifier}</td>
                <td className="left">{patient.sex}</td>
                <td className="left">{patient.nationalId}</td>
                <td className="left">{patient.phoneNumber}</td>
                <td>{patient.recordCount}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
