package uk.gov.hmcts.reform.iacaseapi.domain.handlers.presubmit.editdocs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCase;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.DocumentTag;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.DocumentWithDescription;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.DocumentWithMetadata;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.FtpaApplications;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.Document;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.IdValue;
import uk.gov.hmcts.reform.iacaseapi.domain.handlers.postsubmit.editdocs.EditDocsAuditService;

@MockitoSettings(strictness = Strictness.STRICT_STUBS)
@ExtendWith(MockitoExtension.class)
class EditDocsServiceTest {

    public static final String DOC_ID = "5c39421f-e518-49da-987b-c4c48dffab43";
    public static final String ANOTHER_DOC_ID = "ad22bb0f-5b5a-4a39-bd6d-b966e8602072";
    private static final String DOCUMENT_URL = "https://dm-store/5c39421f-e518-49da-987b-c4c48dffab43";
    private static final String ANOTHER_DOCUMENT_URL = "https://dm-store/ad22bb0f-5b5a-4a39-bd6d-b966e8602072";
    private static final String DOCUMENT_BINARY_URL = "some-document-binary-url";
    private static final String DOCUMENT_FILENAME = "some-document-filename";
    private static final String DOCUMENT_DESCRIPTION = "some-document-description";
    private static final String ANOTHER_DOCUMENT_DESCRIPTION = "some-other-document-description";
    private static final String ANOTHER_DOCUMENT_BINARY_URL = "some-other-document-binary-url";
    private static final String ANOTHER_DOCUMENT_FILENAME = "some-other-document-filename";
    private static final List<String> DOC_ID_LIST = new ArrayList<>(Collections.singletonList(DOC_ID));
    private static final List<String> MULTIPLE_DOC_ID_LIST = new ArrayList<>(List.of(DOC_ID, ANOTHER_DOC_ID));
    private static final List<IdValue<DocumentWithDescription>> DOC_ID_VALUE_LIST = new ArrayList<>(Collections.singletonList(
        buildIdValueWithDescriptionFromParams("", DOC_ID, DOCUMENT_DESCRIPTION)));
    private static final List<IdValue<DocumentWithDescription>> ANOTHER_DOC_ID_VALUE_LIST = new ArrayList<>(Collections.singletonList(
        buildIdValueWithDescriptionFromParams("", ANOTHER_DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION)));
    private static final List<IdValue<DocumentWithDescription>> MULTIPLE_DOC_ID_VALUE_LIST = new ArrayList<>(List.of(
        buildIdValueWithDescriptionFromParams("", DOC_ID, DOCUMENT_DESCRIPTION),
        buildIdValueWithDescriptionFromParams("", ANOTHER_DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION)));
    private static final List<IdValue<DocumentWithDescription>> MULTIPLE_EDITED_DOC_ID_VALUE_LIST = new ArrayList<>(List.of(
        buildIdValueWithDescriptionFromParams("", DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION),
        buildIdValueWithDescriptionFromParams("", ANOTHER_DOC_ID, DOCUMENT_DESCRIPTION)));
    private static final List<IdValue<DocumentWithMetadata>> DOC_ID_VALUE_LIST_DOCUMENT_TAB = new ArrayList<>(Collections.singletonList(
        buildIdValueWithMetadataFromParams("", DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION, DocumentTag.FTPA_APPELLANT)));
    private static final List<IdValue<DocumentWithMetadata>> ANOTHER_DOC_ID_VALUE_LIST_DOCUMENT_TAB = new ArrayList<>(Collections.singletonList(
        buildIdValueWithMetadataFromParams("", ANOTHER_DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION, DocumentTag.FTPA_DECISION_AND_REASONS)));
    private static final List<IdValue<DocumentWithMetadata>> MULTIPLE_EDITED_DOC_ID_VALUE_LIST_DOCUMENT_TAB = new ArrayList<>(List.of(
        buildIdValueWithMetadataFromParams("", DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION, DocumentTag.FTPA_DECISION_AND_REASONS),
        buildIdValueWithMetadataFromParams("", ANOTHER_DOC_ID, DOCUMENT_DESCRIPTION, DocumentTag.FTPA_DECISION_AND_REASONS)));
    private AsylumCase asylumCase;
    @Mock
    private EditDocsAuditService editDocsAuditService;
    @InjectMocks
    private EditDocsService editDocsService;

    @BeforeEach
    public void setUp() {
        asylumCase = new AsylumCase();
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(), any()))
            .willReturn(new ArrayList<>());
    }

    @Test
    void shouldLeaveListsUntouchedWhenNoDocsAreDeleted() {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(
            any(), any(), eq(LEGAL_REPRESENTATIVE_DOCUMENTS)))
            .willReturn(Collections.emptyList());

        IdValue<DocumentWithMetadata> documentWithMetadataIdValue = buildIdValueWithMetadataFromParams(
            "1",
            DOC_ID,
            DOCUMENT_DESCRIPTION,
            DocumentTag.NONE
        );

        IdValue<DocumentWithDescription> documentWithDescriptionIdValue = buildIdValueWithDescriptionFromParams(
            "1",
            DOC_ID,
            DOCUMENT_DESCRIPTION
        );

        AsylumCase before = new AsylumCase();
        before.write(LEGAL_REPRESENTATIVE_DOCUMENTS, new ArrayList<>(List.of(
            documentWithMetadataIdValue)));
        before.write(UPLOAD_THE_NOTICE_OF_DECISION_DOCS, new ArrayList<>(List.of(
            documentWithDescriptionIdValue)));

        asylumCase.write(LEGAL_REPRESENTATIVE_DOCUMENTS, new ArrayList<>(List.of(
            documentWithMetadataIdValue)));
        asylumCase.write(UPLOAD_THE_NOTICE_OF_DECISION_DOCS, new ArrayList<>(List.of(
            documentWithDescriptionIdValue)));

        editDocsService.cleanUpLegalRepDocs(asylumCase, before);

        assertDocumentWithMetadataListEquality(
            new ArrayList<>(List.of(documentWithMetadataIdValue)), asylumCase.read(LEGAL_REPRESENTATIVE_DOCUMENTS));
        assertDocumentWithDescriptionListEquality(
            new ArrayList<>(List.of(documentWithDescriptionIdValue)), asylumCase.read(UPLOAD_THE_NOTICE_OF_DECISION_DOCS));
    }

    @Test
    void shouldRemoveDeletedDocsAndKeepRemainingDocsInBothLists() {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(
            any(), any(), eq(LEGAL_REPRESENTATIVE_DOCUMENTS)))
            .willReturn(List.of(DOC_ID));

        IdValue<DocumentWithMetadata> deletedLegalRepDoc =
            buildIdValueWithMetadataFromParams("1", DOC_ID, DOCUMENT_DESCRIPTION, DocumentTag.NONE);
        IdValue<DocumentWithMetadata> remainingLegalRepDoc =
            buildIdValueWithMetadataFromParams("2", ANOTHER_DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION, DocumentTag.NONE);
        IdValue<DocumentWithDescription> deletedNoticeDoc =
            buildIdValueWithDescriptionFromParams("1", DOC_ID, DOCUMENT_DESCRIPTION);
        IdValue<DocumentWithDescription> remainingNoticeDoc =
            buildIdValueWithDescriptionFromParams("2", ANOTHER_DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION);

        AsylumCase before = new AsylumCase();
        before.write(LEGAL_REPRESENTATIVE_DOCUMENTS,
                     new ArrayList<>(List.of(deletedLegalRepDoc, remainingLegalRepDoc)));
        before.write(UPLOAD_THE_NOTICE_OF_DECISION_DOCS,
                     new ArrayList<>(List.of(deletedNoticeDoc, remainingNoticeDoc)));

        asylumCase.write(LEGAL_REPRESENTATIVE_DOCUMENTS,
                         new ArrayList<>(List.of(remainingLegalRepDoc)));
        asylumCase.write(UPLOAD_THE_NOTICE_OF_DECISION_DOCS,
                         new ArrayList<>(List.of(remainingNoticeDoc)));

        editDocsService.cleanUpLegalRepDocs(asylumCase, before);

        assertDocumentWithMetadataListEquality(
            new ArrayList<>(List.of(remainingLegalRepDoc)), asylumCase.read(LEGAL_REPRESENTATIVE_DOCUMENTS));
        assertDocumentWithDescriptionListEquality(
            new ArrayList<>(List.of(remainingNoticeDoc)), asylumCase.read(UPLOAD_THE_NOTICE_OF_DECISION_DOCS));
    }

    @ParameterizedTest
    @MethodSource({
        "documentIsDeletedScenario",
        "anotherDocumentIsDeletedScenario",
        "theOverviewTabFieldIsNullScenario",
        "documentIsUpdatedScenario"
    })
    void cleanUpOverviewTabDocs(AsylumCase asylum,
                                AsylumCase asylumBefore,
                                List<String> updatedDeletedDocIdsList,
                                @Nullable Document expectedDocument) {

        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(),
            eq(FINAL_DECISION_AND_REASONS_DOCUMENTS))).willReturn(updatedDeletedDocIdsList);

        editDocsService.cleanUpOverviewTabDocs(asylum, asylumBefore);

        Document actualFinalDecisionAndReasonPdf = asylum.read(FINAL_DECISION_AND_REASONS_PDF, Document.class)
            .orElse(null);
        assertThat(actualFinalDecisionAndReasonPdf).isEqualTo(expectedDocument);
    }

    private static Object[] documentIsDeletedScenario() {
        AsylumCase asylumCase = buildCaseWithPopulatedFieldForGivenDoc(
            AsylumCaseFieldDefinition.FINAL_DECISION_AND_REASONS_PDF, buildDocumentGivenDocId());

        return new Object[]{
            new Object[]{
                asylumCase,
                new AsylumCase(),
                new ArrayList<>(Collections.singletonList(DOC_ID)),
                null}
        };
    }

    private static Object[] anotherDocumentIsDeletedScenario() {
        AsylumCase asylumCase = buildCaseWithPopulatedFieldForGivenDoc(
            AsylumCaseFieldDefinition.FINAL_DECISION_AND_REASONS_PDF, buildDocumentGivenDocId());
        asylumCase.write(FINAL_DECISION_AND_REASONS_DOCUMENTS, Collections.singletonList(buildIdValue()));
        Document expectedFinalDecisionAndReasonPdf = buildDocumentGivenDocId();

        return new Object[]{
            new Object[]{
                asylumCase,
                new AsylumCase(),
                new ArrayList<>(Collections.singletonList(ANOTHER_DOC_ID)),
                expectedFinalDecisionAndReasonPdf}
        };
    }

    private static Object[] theOverviewTabFieldIsNullScenario() {
        AsylumCase asylumCase = buildCaseWithPopulatedFieldForGivenDoc(
            AsylumCaseFieldDefinition.FINAL_DECISION_AND_REASONS_PDF, null);

        return new Object[]{
            new Object[]{
                asylumCase,
                new AsylumCase(),
                new ArrayList<>(Collections.singletonList(DOC_ID)),
                null}
        };
    }

    private static Object[] documentIsUpdatedScenario() {
        AsylumCase asylumCase = buildCaseWithPopulatedFieldForGivenDoc(
            AsylumCaseFieldDefinition.FINAL_DECISION_AND_REASONS_PDF, buildDocumentGivenDocId());
        asylumCase.write(FINAL_DECISION_AND_REASONS_DOCUMENTS, Collections.singletonList(buildIdValue()));
        Document expectedFinalDecisionAndReasonPdf = buildDocumentGivenDocId();

        return new Object[]{
            new Object[]{
                asylumCase,
                new AsylumCase(),
                new ArrayList<>(Collections.singletonList(DOC_ID)),
                expectedFinalDecisionAndReasonPdf}
        };
    }

    private static AsylumCase buildCaseWithPopulatedFieldForGivenDoc(AsylumCaseFieldDefinition documentType, Document document) {
        AsylumCase asylumCase = new AsylumCase();
        asylumCase.write(documentType, document);
        return asylumCase;
    }

    private static Document buildDocumentGivenDocId() {
        return new Document("http://dm-store/" + DOC_ID, "", "");
    }

    private static DocumentWithMetadata buildDocWithMeta() {
        return new DocumentWithMetadata(buildDocumentGivenDocId(), "", "", DocumentTag.NONE);
    }

    private static IdValue<DocumentWithMetadata> buildIdValue() {
        return new IdValue<>("1", buildDocWithMeta());
    }

    @ParameterizedTest
    @MethodSource({
        "appellantDecisionAndReasons",
        "respondentDecisionAndReasons",
        "appellantGroundsForAppeal",
        "respondentGroundsForAppeal",
        "appellantSupportingEvidence",
        "respondentSupportingEvidence"
    })
    void cleanUpOverviewTabAndFtpaTabsDoesNotNeedCleaning(AsylumCaseFieldDefinition documentTabList, AsylumCaseFieldDefinition overviewTabList) {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(), eq(documentTabList)))
            .willReturn(DOC_ID_LIST);

        asylumCase.write(overviewTabList, Optional.of(ANOTHER_DOC_ID_VALUE_LIST));
        asylumCase.write(documentTabList, Optional.of(ANOTHER_DOC_ID_VALUE_LIST_DOCUMENT_TAB));

        assertDocumentWithDescriptionListEquality(ANOTHER_DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));

        editDocsService.cleanUpOverviewTabDocs(asylumCase, asylumCase);

        assertDocumentWithDescriptionListEquality(ANOTHER_DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
    }

    @ParameterizedTest
    @MethodSource({
        "appellantDecisionAndReasons",
        "respondentDecisionAndReasons",
        "appellantGroundsForAppeal",
        "respondentGroundsForAppeal",
        "appellantSupportingEvidence",
        "respondentSupportingEvidence"
    })
    void cleanUpOverviewTabAndFtpaTabsNeedsCleaning(AsylumCaseFieldDefinition documentTabList, AsylumCaseFieldDefinition overviewTabList) {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(), eq(documentTabList)))
            .willReturn(DOC_ID_LIST);

        asylumCase.write(overviewTabList, Optional.of(DOC_ID_VALUE_LIST));

        assertDocumentWithDescriptionListEquality(DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));

        editDocsService.cleanUpOverviewTabDocs(asylumCase, asylumCase);

        assertDocumentWithDescriptionListEquality(new ArrayList<>(), asylumCase.read(overviewTabList));
    }

    @ParameterizedTest
    @MethodSource({
        "appellantDecisionAndReasons",
        "respondentDecisionAndReasons"
    })
    void ftpaDecisionDocumentIsUpdated(AsylumCaseFieldDefinition documentTabList, AsylumCaseFieldDefinition overviewTabList) {
        asylumCase.write(overviewTabList, Optional.of(DOC_ID_VALUE_LIST));
        asylumCase.write(documentTabList, Optional.of(ANOTHER_DOC_ID_VALUE_LIST_DOCUMENT_TAB));

        assertDocumentWithDescriptionListEquality(DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
        assertDocumentWithMetadataListEquality(ANOTHER_DOC_ID_VALUE_LIST_DOCUMENT_TAB, asylumCase.read(documentTabList));

        editDocsService.cleanUpOverviewTabDocs(asylumCase, asylumCase);

        assertDocumentWithDescriptionListEquality(ANOTHER_DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
    }

    @ParameterizedTest
    @MethodSource({
        "appellantGroundsForAppeal",
        "respondentGroundsForAppeal",
        "appellantSupportingEvidence",
        "respondentSupportingEvidence"
    })
    void ftpaNonDecisionDocumentDescriptionsAreUpdated(AsylumCaseFieldDefinition documentTabList, AsylumCaseFieldDefinition overviewTabList) {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(), eq(documentTabList)))
            .willReturn(DOC_ID_LIST);
        asylumCase.write(overviewTabList, Optional.of(DOC_ID_VALUE_LIST));
        asylumCase.write(documentTabList, Optional.of(DOC_ID_VALUE_LIST_DOCUMENT_TAB));

        assertDocumentWithDescriptionListEquality(DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
        assertDocumentWithMetadataListEquality(DOC_ID_VALUE_LIST_DOCUMENT_TAB, asylumCase.read(documentTabList));

        editDocsService.cleanUpOverviewTabDocs(asylumCase, asylumCase);
        List<IdValue<DocumentWithDescription>> expectedValue = new ArrayList<>(Collections.singletonList(
            buildIdValueWithDescriptionFromParams("", DOC_ID, ANOTHER_DOCUMENT_DESCRIPTION)));
        assertDocumentWithDescriptionListEquality(expectedValue, asylumCase.read(overviewTabList));
    }

    @ParameterizedTest
    @MethodSource({
        "appellantGroundsForAppeal",
        "respondentGroundsForAppeal",
        "appellantSupportingEvidence",
        "respondentSupportingEvidence"
    })
    void ftpaNonDecisionDocumentsAreRemovedFromOverviewIfDocumentChanges(AsylumCaseFieldDefinition documentTabList, AsylumCaseFieldDefinition overviewTabList) {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(), eq(documentTabList)))
            .willReturn(DOC_ID_LIST);
        asylumCase.write(overviewTabList, Optional.of(DOC_ID_VALUE_LIST));
        asylumCase.write(documentTabList, Optional.of(ANOTHER_DOC_ID_VALUE_LIST_DOCUMENT_TAB));

        assertDocumentWithDescriptionListEquality(DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
        assertDocumentWithMetadataListEquality(ANOTHER_DOC_ID_VALUE_LIST_DOCUMENT_TAB, asylumCase.read(documentTabList));

        editDocsService.cleanUpOverviewTabDocs(asylumCase, asylumCase);

        assertDocumentWithDescriptionListEquality(new ArrayList<>(), asylumCase.read(overviewTabList));
    }

    @ParameterizedTest
    @MethodSource({
        "appellantDecisionAndReasons",
        "respondentDecisionAndReasons",
        "appellantGroundsForAppeal",
        "respondentGroundsForAppeal",
        "appellantSupportingEvidence",
        "respondentSupportingEvidence"
    })
    void ftpaMultipleDecisionDocumentsAreUpdated(AsylumCaseFieldDefinition documentTabList, AsylumCaseFieldDefinition overviewTabList) {
        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(any(), any(), eq(documentTabList)))
            .willReturn(MULTIPLE_DOC_ID_LIST);

        asylumCase.write(overviewTabList, Optional.of(MULTIPLE_DOC_ID_VALUE_LIST));
        asylumCase.write(documentTabList, Optional.of(MULTIPLE_EDITED_DOC_ID_VALUE_LIST_DOCUMENT_TAB));

        assertDocumentWithDescriptionListEquality(MULTIPLE_DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
        assertDocumentWithMetadataListEquality(MULTIPLE_EDITED_DOC_ID_VALUE_LIST_DOCUMENT_TAB, asylumCase.read(documentTabList));

        editDocsService.cleanUpOverviewTabDocs(asylumCase, asylumCase);

        assertDocumentWithDescriptionListEquality(MULTIPLE_EDITED_DOC_ID_VALUE_LIST, asylumCase.read(overviewTabList));
    }

    private static Object[] appellantDecisionAndReasons() {
        return new Object[]{
            new Object[]{
                ALL_FTPA_APPELLANT_DECISION_DOCS,
                FTPA_APPELLANT_DECISION_DOCUMENT}
        };
    }

    private static Object[] respondentDecisionAndReasons() {
        return new Object[]{
            new Object[]{
                ALL_FTPA_RESPONDENT_DECISION_DOCS,
                FTPA_RESPONDENT_DECISION_DOCUMENT}
        };
    }

    private static Object[] appellantGroundsForAppeal() {
        return new Object[]{
            new Object[]{
                FTPA_APPELLANT_DOCUMENTS,
                FTPA_APPELLANT_GROUNDS_DOCUMENTS}
        };
    }

    private static Object[] respondentGroundsForAppeal() {
        return new Object[]{
            new Object[]{
                FTPA_RESPONDENT_DOCUMENTS,
                FTPA_RESPONDENT_GROUNDS_DOCUMENTS}
        };
    }

    private static Object[] appellantSupportingEvidence() {
        return new Object[]{
            new Object[]{
                FTPA_APPELLANT_DOCUMENTS,
                FTPA_APPELLANT_EVIDENCE_DOCUMENTS}
        };
    }

    private static Object[] respondentSupportingEvidence() {
        return new Object[]{
            new Object[]{
                FTPA_RESPONDENT_DOCUMENTS,
                FTPA_RESPONDENT_EVIDENCE_DOCUMENTS}
        };
    }

    private static Object[] reasonsForAppealCleanupScenario() {
        return new Object[]{
            new Object[]{
                LEGAL_REPRESENTATIVE_DOCUMENTS,
                REASONS_FOR_APPEAL_DOCUMENTS
            }
        };
    }

    private void assertDocumentWithDescriptionListEquality(List<IdValue<DocumentWithDescription>> expected, Optional<List<IdValue<DocumentWithDescription>>> actual) {
        assertThat(actual).isEqualTo(Optional.of(expected));
    }

    private void assertDocumentWithMetadataListEquality(List<IdValue<DocumentWithMetadata>> expected, Optional<List<IdValue<DocumentWithMetadata>>> actual) {
        assertThat(actual).isEqualTo(Optional.of(expected));
    }

    private static IdValue<DocumentWithMetadata> buildIdValueWithMetadataFromParams(String idValue, String docId, String description, DocumentTag tag) {
        return new IdValue<>(idValue, new DocumentWithMetadata(new Document("https://dm-store/" + docId, "https://dm-store/" + docId + "/binary", DOCUMENT_FILENAME), description, "10-02-2023", tag));
    }

    private static IdValue<DocumentWithDescription> buildIdValueWithDescriptionFromParams(String idValue, String docId, String description) {
        return new IdValue<>(idValue, new DocumentWithDescription(new Document("https://dm-store/" + docId, "https://dm-store/" + docId + "/binary", DOCUMENT_FILENAME), description));
    }

    @ParameterizedTest
    @MethodSource("reasonsForAppealCleanupScenario")
    void shouldClearReasonsForAppealFieldsWhenDocumentsBecomeEmpty() {

        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(
                any(), any(), eq(LEGAL_REPRESENTATIVE_DOCUMENTS)))
                .willReturn(DOC_ID_LIST);

        asylumCase.write(
                REASONS_FOR_APPEAL_DOCUMENTS,
                Optional.of(DOC_ID_VALUE_LIST)
        );

        asylumCase.write(REASONS_FOR_APPEAL_DECISION, "");
        asylumCase.write(REASONS_FOR_APPEAL_DATE_UPLOADED, "2026-05-20");

        editDocsService.cleanUpAppealTabDocs(asylumCase, asylumCase);

        assertDocumentWithMetadataListEquality(
                new ArrayList<>(),
                asylumCase.read(REASONS_FOR_APPEAL_DOCUMENTS)
        );

        assertThat(asylumCase.read(REASONS_FOR_APPEAL_DECISION)).isEmpty();
        assertThat(asylumCase.read(REASONS_FOR_APPEAL_DATE_UPLOADED)).isEmpty();
    }

    @Test
    void shouldClearFtpaApplicationDateAndApplicantWhenAllDocumentsBecomeEmpty() {

        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(
                any(), any(), eq(FTPA_APPELLANT_DOCUMENTS)))
                .willReturn(DOC_ID_LIST);

        given(editDocsAuditService.getUpdatedAndDeletedDocIdsForGivenField(
                any(), any(), eq(FTPA_RESPONDENT_DOCUMENTS)))
                .willReturn(new ArrayList<>());

        FtpaApplications ftpaApplication =
                FtpaApplications.builder()
                        .ftpaApplicant("appellant")
                        .ftpaDecisionDate("2024-02-02")
                        .build();

        ftpaApplication.setFtpaOutOfTimeDocuments(
                new ArrayList<>(DOC_ID_VALUE_LIST));
        ftpaApplication.setFtpaGroundsDocuments(
                new ArrayList<>());
        ftpaApplication.setFtpaEvidenceDocuments(
                new ArrayList<>());

        ftpaApplication.setFtpaApplicationDate("2026-05-20");
        ftpaApplication.setFtpaApplicant("appellant");

        asylumCase.write(
                FTPA_LIST,
                List.of(new IdValue<>("1", ftpaApplication))
        );

        editDocsService.cleanUpOverviewTabDocs(
                asylumCase,
                asylumCase
        );

        Optional<List<IdValue<FtpaApplications>>> updatedFtpaList =
                asylumCase.read(FTPA_LIST);

        assertThat(updatedFtpaList.orElseThrow()).isEmpty();
    }

}
