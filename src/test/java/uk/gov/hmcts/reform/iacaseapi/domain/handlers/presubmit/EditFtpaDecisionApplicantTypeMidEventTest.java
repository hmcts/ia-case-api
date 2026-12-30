package uk.gov.hmcts.reform.iacaseapi.domain.handlers.presubmit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.FTPA_DECISION_UPDATED_CONFIRMATION;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.UPDATE_FTPA_CURRENT_DECISION_TEXT;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.UPDATE_FTPA_DECISION_OUTCOME_TYPE;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCase;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.CaseDetails;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.Event;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.Callback;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.PreSubmitCallbackResponse;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.PreSubmitCallbackStage;
import uk.gov.hmcts.reform.iacaseapi.domain.service.CurrentFtpaDecisionResolver;

@ExtendWith(MockitoExtension.class)
class EditFtpaDecisionApplicantTypeMidEventTest {

    @Mock
    private Callback<AsylumCase> callback;
    @Mock
    private CaseDetails<AsylumCase> caseDetails;
    @Mock
    private AsylumCase asylumCase;
    @Mock
    private CurrentFtpaDecisionResolver resolver;

    private EditFtpaDecisionApplicantTypeMidEvent midEvent;

    @BeforeEach
    void setUp() {
        midEvent = new EditFtpaDecisionApplicantTypeMidEvent(resolver);
    }

    private void givenValidCallback() {
        when(callback.getEvent()).thenReturn(Event.UPDATE_FTPA_DECISION);
        when(callback.getPageId()).thenReturn(EditFtpaDecisionApplicantTypeMidEvent.APPLICANT_TYPE_PAGE_ID);
        when(callback.getCaseDetails()).thenReturn(caseDetails);
        when(caseDetails.getCaseData()).thenReturn(asylumCase);
    }

    @Test
    void should_write_current_decision_for_selected_party() {
        givenValidCallback();
        when(resolver.getApplicantType(asylumCase)).thenReturn(Optional.of("respondent"));
        when(resolver.getCurrentDecisionLabel(asylumCase, "respondent"))
            .thenReturn(Optional.of("Review decision under rule 35 - Resident Judge only"));

        PreSubmitCallbackResponse<AsylumCase> response =
            midEvent.handle(PreSubmitCallbackStage.MID_EVENT, callback);

        assertThat(response.getErrors()).isEmpty();
        verify(asylumCase).clear(FTPA_DECISION_UPDATED_CONFIRMATION);
        verify(asylumCase).clear(UPDATE_FTPA_DECISION_OUTCOME_TYPE);
        verify(asylumCase).write(
            UPDATE_FTPA_CURRENT_DECISION_TEXT, "Review decision under rule 35 - Resident Judge only");
    }

    @Test
    void should_error_when_selected_appellant_not_decided() {
        givenValidCallback();
        when(resolver.getApplicantType(asylumCase)).thenReturn(Optional.of("appellant"));
        when(resolver.getCurrentDecisionLabel(asylumCase, "appellant")).thenReturn(Optional.empty());

        PreSubmitCallbackResponse<AsylumCase> response =
            midEvent.handle(PreSubmitCallbackStage.MID_EVENT, callback);

        assertThat(response.getErrors())
            .containsExactly("There is no FTPA decision for the Appellant to update.");
        verify(asylumCase, never()).write(eq(UPDATE_FTPA_CURRENT_DECISION_TEXT), any());
    }

    @Test
    void should_error_when_selected_home_office_not_decided() {
        givenValidCallback();
        when(resolver.getApplicantType(asylumCase)).thenReturn(Optional.of("respondent"));
        when(resolver.getCurrentDecisionLabel(asylumCase, "respondent")).thenReturn(Optional.empty());

        PreSubmitCallbackResponse<AsylumCase> response =
            midEvent.handle(PreSubmitCallbackStage.MID_EVENT, callback);

        assertThat(response.getErrors())
            .containsExactly("There is no FTPA decision for the Home Office to update.");
    }

    @Test
    void should_throw_when_no_applicant_type() {
        givenValidCallback();
        when(resolver.getApplicantType(asylumCase)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> midEvent.handle(PreSubmitCallbackStage.MID_EVENT, callback))
            .isExactlyInstanceOf(IllegalStateException.class)
            .hasMessage("ftpaApplicantType is not present");
    }

    @Test
    void should_only_handle_mid_event_on_applicant_type_page() {
        for (String pageId : new String[] {
            EditFtpaDecisionApplicantTypeMidEvent.APPLICANT_TYPE_PAGE_ID, "otherPage", null}) {
            when(callback.getPageId()).thenReturn(pageId);
            for (Event event : Event.values()) {
                when(callback.getEvent()).thenReturn(event);
                for (PreSubmitCallbackStage stage : PreSubmitCallbackStage.values()) {
                    assertThat(midEvent.canHandle(stage, callback)).isEqualTo(
                        stage == PreSubmitCallbackStage.MID_EVENT
                            && event == Event.UPDATE_FTPA_DECISION
                            && EditFtpaDecisionApplicantTypeMidEvent.APPLICANT_TYPE_PAGE_ID.equals(pageId));
                }
            }
        }
    }

    @Test
    void should_throw_if_cannot_handle() {
        assertThatThrownBy(() -> midEvent.handle(PreSubmitCallbackStage.ABOUT_TO_SUBMIT, callback))
            .isExactlyInstanceOf(IllegalStateException.class)
            .hasMessage("Cannot handle callback");
    }

    @Test
    void should_not_allow_null_arguments() {
        assertThatThrownBy(() -> midEvent.canHandle(null, callback))
            .isExactlyInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> midEvent.canHandle(PreSubmitCallbackStage.MID_EVENT, null))
            .isExactlyInstanceOf(NullPointerException.class);
    }
}
