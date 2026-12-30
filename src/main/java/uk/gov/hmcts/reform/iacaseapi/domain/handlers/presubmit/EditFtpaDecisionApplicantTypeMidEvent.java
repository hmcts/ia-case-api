package uk.gov.hmcts.reform.iacaseapi.domain.handlers.presubmit;

import static java.util.Objects.requireNonNull;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.FTPA_DECISION_UPDATED_CONFIRMATION;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.UPDATE_FTPA_CURRENT_DECISION_TEXT;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.UPDATE_FTPA_DECISION_OUTCOME_TYPE;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.Parties.APPELLANT;

import java.util.Optional;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCase;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.Event;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.Callback;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.PreSubmitCallbackResponse;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.PreSubmitCallbackStage;
import uk.gov.hmcts.reform.iacaseapi.domain.handlers.PreSubmitCallbackHandler;
import uk.gov.hmcts.reform.iacaseapi.domain.service.CurrentFtpaDecisionResolver;

@Component
public class EditFtpaDecisionApplicantTypeMidEvent implements PreSubmitCallbackHandler<AsylumCase> {

    static final String APPLICANT_TYPE_PAGE_ID = "updateFtpaApplicantType";
    static final String NO_DECISION_FOR_PARTY_ERROR = "There is no FTPA decision for the %s to update.";

    private final CurrentFtpaDecisionResolver currentFtpaDecisionResolver;

    public EditFtpaDecisionApplicantTypeMidEvent(CurrentFtpaDecisionResolver currentFtpaDecisionResolver) {
        this.currentFtpaDecisionResolver = currentFtpaDecisionResolver;
    }

    public boolean canHandle(
        PreSubmitCallbackStage callbackStage,
        Callback<AsylumCase> callback
    ) {
        requireNonNull(callbackStage, "callbackStage must not be null");
        requireNonNull(callback, "callback must not be null");

        return callbackStage == PreSubmitCallbackStage.MID_EVENT
            && callback.getEvent() == Event.UPDATE_FTPA_DECISION
            && APPLICANT_TYPE_PAGE_ID.equals(callback.getPageId());
    }

    public PreSubmitCallbackResponse<AsylumCase> handle(
        PreSubmitCallbackStage callbackStage,
        Callback<AsylumCase> callback
    ) {
        if (!canHandle(callbackStage, callback)) {
            throw new IllegalStateException("Cannot handle callback");
        }

        final AsylumCase asylumCase = callback.getCaseDetails().getCaseData();
        PreSubmitCallbackResponse<AsylumCase> response = new PreSubmitCallbackResponse<>(asylumCase);

        final String applicantType = currentFtpaDecisionResolver.getApplicantType(asylumCase)
            .orElseThrow(() -> new IllegalStateException("ftpaApplicantType is not present"));

        Optional<String> currentDecisionLabel =
            currentFtpaDecisionResolver.getCurrentDecisionLabel(asylumCase, applicantType);

        if (currentDecisionLabel.isEmpty()) {
            response.addError(NO_DECISION_FOR_PARTY_ERROR.formatted(partyLabel(applicantType)));
            return response;
        }

        // The judge may have come back to this page and switched party, so drop answers given for the other one
        asylumCase.clear(FTPA_DECISION_UPDATED_CONFIRMATION);
        asylumCase.clear(UPDATE_FTPA_DECISION_OUTCOME_TYPE);

        asylumCase.write(UPDATE_FTPA_CURRENT_DECISION_TEXT, currentDecisionLabel.get());

        return response;
    }

    private String partyLabel(String applicantType) {
        return APPELLANT.toString().equals(applicantType) ? "Appellant" : "Home Office";
    }
}
