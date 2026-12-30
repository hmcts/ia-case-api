package uk.gov.hmcts.reform.iacaseapi.domain.handlers.presubmit;

import static java.util.Objects.requireNonNull;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.UPDATE_FTPA_CURRENT_DECISION_TEXT;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.Parties.APPELLANT;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.Parties.RESPONDENT;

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
public class EditFtpaDecisionPreparer implements PreSubmitCallbackHandler<AsylumCase> {

    static final String NO_FTPA_DECISION_ERROR = "There is no FTPA decision to update.";

    private final CurrentFtpaDecisionResolver currentFtpaDecisionResolver;

    public EditFtpaDecisionPreparer(CurrentFtpaDecisionResolver currentFtpaDecisionResolver) {
        this.currentFtpaDecisionResolver = currentFtpaDecisionResolver;
    }

    public boolean canHandle(
        PreSubmitCallbackStage callbackStage,
        Callback<AsylumCase> callback
    ) {
        requireNonNull(callbackStage, "callbackStage must not be null");
        requireNonNull(callback, "callback must not be null");

        return callbackStage == PreSubmitCallbackStage.ABOUT_TO_START
            && callback.getEvent() == Event.UPDATE_FTPA_DECISION;
    }

    public PreSubmitCallbackResponse<AsylumCase> handle(
        PreSubmitCallbackStage callbackStage,
        Callback<AsylumCase> callback
    ) {
        if (!canHandle(callbackStage, callback)) {
            throw new IllegalStateException("Cannot handle callback");
        }

        AsylumCase asylumCase = callback.getCaseDetails().getCaseData();
        PreSubmitCallbackResponse<AsylumCase> response = new PreSubmitCallbackResponse<>(asylumCase);

        if (currentFtpaDecisionResolver.haveBothPartiesApplied(asylumCase)) {
            boolean anyDecided = currentFtpaDecisionResolver.isDecided(asylumCase, APPELLANT.toString())
                || currentFtpaDecisionResolver.isDecided(asylumCase, RESPONDENT.toString());

            if (!anyDecided) {
                response.addError(NO_FTPA_DECISION_ERROR);
                return response;
            }

            currentFtpaDecisionResolver.clearUpdateFtpaDecisionFields(asylumCase);

            // Pre-fill for the stored party; the applicant type mid-event overwrites it with the judge's choice
            currentFtpaDecisionResolver.getApplicantType(asylumCase)
                .flatMap(applicantType -> currentFtpaDecisionResolver.getCurrentDecisionLabel(asylumCase, applicantType))
                .ifPresent(label -> asylumCase.write(UPDATE_FTPA_CURRENT_DECISION_TEXT, label));

            return response;
        }

        Optional<String> currentDecisionLabel = currentFtpaDecisionResolver.getApplicantType(asylumCase)
            .flatMap(applicantType -> currentFtpaDecisionResolver.getCurrentDecisionLabel(asylumCase, applicantType));

        if (currentDecisionLabel.isEmpty()) {
            response.addError(NO_FTPA_DECISION_ERROR);
            return response;
        }

        currentFtpaDecisionResolver.clearUpdateFtpaDecisionFields(asylumCase);

        asylumCase.write(UPDATE_FTPA_CURRENT_DECISION_TEXT, currentDecisionLabel.get());

        return response;
    }
}
