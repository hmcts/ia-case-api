package uk.gov.hmcts.reform.iacaseapi.domain.handlers;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.ClassPathResource;
import uk.gov.hmcts.reform.iacaseapi.domain.DateProvider;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.*;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.CaseDetails;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.Event;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.HomeOfficeAppellant;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.State;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.Callback;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.callback.PreSubmitCallbackResponse;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.*;
import uk.gov.hmcts.reform.iacaseapi.domain.service.DirectionAppender;
import uk.gov.hmcts.reform.iacaseapi.domain.service.HomeOfficeReferenceService;
import uk.gov.hmcts.reform.iacaseapi.domain.service.LocationBasedFeatureToggler;
import uk.gov.hmcts.reform.iacaseapi.domain.service.PartyIdService;
import uk.gov.hmcts.reform.iacaseapi.infrastructure.CryptoUtils;
import uk.gov.hmcts.reform.iacaseapi.infrastructure.clients.model.ccd.OrganisationPolicy;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static java.util.Collections.emptyList;
import static org.apache.commons.lang3.ObjectUtils.isEmpty;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition.*;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.HearingAdjournmentDay.BEFORE_HEARING_DATE;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.HearingAdjournmentDay.ON_HEARING_DATE;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.HelpWithFeesOption.WILL_PAY_FOR_APPEAL;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.OutOfCountryCircumstances.ENTRY_CLEARANCE_DECISION;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.OutOfCountryDecisionType.REFUSAL_OF_HUMAN_RIGHTS;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.OutOfCountryDecisionType.REFUSE_PERMIT;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.StrategicCaseFlagType.*;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.StrategicCaseFlagType.LITIGATION_FRIEND;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.YesOrNo.NO;
import static uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.YesOrNo.YES;
import static uk.gov.hmcts.reform.iacaseapi.domain.handlers.presubmit.statutorytimeframe24weeks.STF24WeeksUtils.getEffectiveState;
import static uk.gov.hmcts.reform.iacaseapi.domain.service.StrategicCaseFlagService.ACTIVE_STATUS;

@Slf4j
public class HandlerUtils {

    public static final String ON_THE_PAPERS = "ONPPRS";
    public static final Pattern HOME_OFFICE_REF_PATTERN = Pattern
        .compile("^([0-9]{4}\\-[0-9]{4}\\-[0-9]{4}\\-[0-9]{4})$");
    public static final Pattern GWF_PATTERN = Pattern
        .compile("^(GWF[0-9]{9})$");
    public static final Set<State> supportedAdd24wFlagStates = Set.of(
        State.PENDING_PAYMENT,
        State.APPEAL_SUBMITTED,
        State.AWAITING_RESPONDENT_EVIDENCE
    );

    private static final ObjectMapper objectMapper = new JsonMapper();

    private HandlerUtils() {
    }

    public static String getUserErrorHelpText(boolean isAdmin) {
        String adminError = "If you need help, please contact the Home Office 'HMCTS Portal Validation Team' at HO_HMCTS_Portal@homeoffice.gov.uk.";
        String userError = "If you need help, please use the Home Office help form in the bullet points on this page.";
        return isAdmin ? adminError : userError;
    }

    public static String getInvalidHomeOfficeReference(boolean isAdmin) {
        String error = "You should enter the UAN or GWF reference exactly as it appears on the decision letter. " +
            "This can often be found in the 'How to appeal' section. The UAN is 16 digits with dashes. " +
            "The GWF starts with the letters \"GWF\" and then has 9 digits. ";
        return error + getUserErrorHelpText(isAdmin);
    }

    public static boolean isAipJourney(AsylumCase asylumCase) {
        return asylumCase.read(JOURNEY_TYPE, JourneyType.class)
            .map(journeyType -> journeyType == JourneyType.AIP)
            .orElse(false);
    }

    public static boolean isRepJourney(AsylumCase asylumCase) {
        return asylumCase.read(JOURNEY_TYPE, JourneyType.class)
            .map(journeyType -> journeyType == JourneyType.REP)
            .orElse(true);
    }

    public static boolean isRepToAipJourney(AsylumCase asylumCase) {
        return (asylumCase.read(PREV_JOURNEY_TYPE, JourneyType.class).orElse(null) == JourneyType.REP)
            && isAipJourney(asylumCase);
    }

    public static boolean isAipToRepJourney(AsylumCase asylumCase) {
        return (asylumCase.read(PREV_JOURNEY_TYPE, JourneyType.class).orElse(null) == JourneyType.AIP)
            && isRepJourney(asylumCase);
    }

    public static boolean is24WeekStfCase(AsylumCase asylumCase) {
        return asylumCase.read(STF_24W_PREVIOUS_STATUS_WAS_YES_AUTO_GENERATED, YesOrNo.class)
            .map(status -> status == YES)
            .orElse(false);
    }

    public static boolean isCurrently24WeekStfCase(AsylumCase asylumCase) {
        return asylumCase.read(STF_24W_CURRENT_STATUS_AUTO_GENERATED, YesOrNo.class)
            .map(status -> status == YES)
            .orElse(false);
    }

    public static void formatHearingAdjustmentResponses(AsylumCase asylumCase) {
        formatHearingAdjustmentResponse(asylumCase, VULNERABILITIES_TRIBUNAL_RESPONSE, IS_VULNERABILITIES_ALLOWED)
            .ifPresent(response -> asylumCase.write(VULNERABILITIES_DECISION_FOR_DISPLAY, response));
        formatHearingAdjustmentResponse(asylumCase, REMOTE_VIDEO_CALL_TRIBUNAL_RESPONSE, IS_REMOTE_HEARING_ALLOWED)
            .ifPresent(response -> asylumCase.write(REMOTE_HEARING_DECISION_FOR_DISPLAY, response));
        formatHearingAdjustmentResponse(asylumCase, MULTIMEDIA_TRIBUNAL_RESPONSE, IS_MULTIMEDIA_ALLOWED)
            .ifPresent(response -> asylumCase.write(MULTIMEDIA_DECISION_FOR_DISPLAY, response));
        formatHearingAdjustmentResponse(asylumCase, SINGLE_SEX_COURT_TRIBUNAL_RESPONSE, IS_SINGLE_SEX_COURT_ALLOWED)
            .ifPresent(response -> asylumCase.write(SINGLE_SEX_COURT_DECISION_FOR_DISPLAY, response));
        formatHearingAdjustmentResponse(asylumCase, IN_CAMERA_COURT_TRIBUNAL_RESPONSE, IS_IN_CAMERA_COURT_ALLOWED)
            .ifPresent(response -> asylumCase.write(IN_CAMERA_COURT_DECISION_FOR_DISPLAY, response));
        formatHearingAdjustmentResponse(asylumCase, ADDITIONAL_TRIBUNAL_RESPONSE, IS_ADDITIONAL_ADJUSTMENTS_ALLOWED)
            .ifPresent(response -> asylumCase.write(OTHER_DECISION_FOR_DISPLAY, response));
    }

    public static String getAppellantFullName(AsylumCase asylumCase) {
        return asylumCase.read(APPELLANT_NAME_FOR_DISPLAY, String.class).orElseGet(() -> {
            final String appellantGivenNames = asylumCase
                .read(APPELLANT_GIVEN_NAMES, String.class)
                .orElseThrow(() -> new IllegalStateException("Appellant given names required"));
            final String appellantFamilyName = asylumCase
                .read(APPELLANT_FAMILY_NAME, String.class)
                .orElseThrow(() -> new IllegalStateException("Appellant family name required"));
            return appellantGivenNames + " " + appellantFamilyName;
        });
    }

    private static Optional<String> formatHearingAdjustmentResponse(
        AsylumCase asylumCase,
        AsylumCaseFieldDefinition responseDefinition,
        AsylumCaseFieldDefinition decisionDefinition) {
        String response = asylumCase.read(responseDefinition, String.class).orElse(null);
        String decision = asylumCase.read(decisionDefinition, String.class).orElse(null);

        return !(response == null || decision == null) ? Optional.of(decision + " - " + response) : Optional.empty();
    }

    public static void checkAndUpdateAutoHearingRequestEnabled(LocationBasedFeatureToggler locationBasedFeatureToggler, AsylumCase asylumCase) {
        if (locationBasedFeatureToggler.isAutoHearingRequestEnabled(asylumCase) == YES) {
            asylumCase.write(AUTO_HEARING_REQUEST_ENABLED, YES);
        } else {
            asylumCase.write(AUTO_HEARING_REQUEST_ENABLED, NO);
        }
    }

    public static void setDefaultAutoListHearingValue(AsylumCase asylumCase) {
        boolean isHearingOnThePaper = asylumCase.read(HEARING_CHANNEL, DynamicList.class)
            .map(hearingChannels -> hearingChannels.getListItems().stream()
                .anyMatch(c -> c.getCode().equals(ON_THE_PAPERS)))
            .orElse(false);

        if (isHearingOnThePaper || hasActiveFlags(asylumCase)) {
            asylumCase.write(AUTO_LIST_HEARING, NO);
        } else {
            asylumCase.write(AUTO_LIST_HEARING, YES);
        }
    }

    private static boolean hasActiveFlags(AsylumCase asylumCase) {
        List<StrategicCaseFlag> appellantLevelFlags = asylumCase.read(APPELLANT_LEVEL_FLAGS, StrategicCaseFlag.class)
            .map(List::of).orElse(emptyList());

        List<StrategicCaseFlag> caseLevelFlag = asylumCase.read(CASE_LEVEL_FLAGS, StrategicCaseFlag.class)
            .map(List::of).orElse(emptyList());

        boolean hasActiveFlags = false;

        List<String> flagTypesToCheck = List.of(
            SIGN_LANGUAGE_INTERPRETER.getFlagCode(), FOREIGN_NATIONAL_OFFENDER.getFlagCode(),
            AUDIO_VIDEO_EVIDENCE.getFlagCode(), LITIGATION_FRIEND.getFlagCode(), LACKING_CAPACITY.getFlagCode()
        );

        if (!appellantLevelFlags.isEmpty()) {
            hasActiveFlags = generateFlagDetailsList(appellantLevelFlags)
                .stream().anyMatch(detail -> flagTypesToCheck.contains(detail.getValue().getFlagCode())
                    && ACTIVE_STATUS.equals(detail.getValue().getStatus()));
        }

        if (!caseLevelFlag.isEmpty()) {
            hasActiveFlags |= generateFlagDetailsList(caseLevelFlag)
                .stream().anyMatch(detail -> PRESIDENTIAL_PANEL.getFlagCode().equals(detail.getValue().getFlagCode())
                    && ACTIVE_STATUS.equals(detail.getValue().getStatus()));
        }

        return hasActiveFlags;
    }

    private static List<CaseFlagDetail> generateFlagDetailsList(List<StrategicCaseFlag> allCaseFlags) {
        return allCaseFlags.stream()
            .filter(flag -> !isEmpty(flag.getDetails()))
            .flatMap(flag -> flag.getDetails().stream())
            .collect(Collectors.toList());
    }

    public static boolean isPanelRequired(AsylumCase asylumCase) {
        return asylumCase.read(IS_PANEL_REQUIRED, YesOrNo.class)
            .map(yesOrNo -> YES == yesOrNo).orElse(false);
    }

    public static boolean isIntegrated(AsylumCase asylumCase) {
        return asylumCase.read(IS_INTEGRATED, YesOrNo.class)
            .map(integrated -> YES == integrated).orElse(false);
    }

    public static boolean relistCaseImmediately(AsylumCase asylumCase, boolean required) {
        Optional<YesOrNo> relistOptional = asylumCase.read(RELIST_CASE_IMMEDIATELY, YesOrNo.class);
        if (relistOptional.isPresent() || !required) {
            return relistOptional.map(relist -> YES == relist).orElse(false);
        } else {
            throw new IllegalStateException("Response to relist case immediately is not present");
        }
    }

    public static boolean adjournedBeforeHearingDay(AsylumCase asylumCase) {
        return asylumCase
            .read(HEARING_ADJOURNMENT_WHEN, HearingAdjournmentDay.class)
            .map(adjournedDay -> BEFORE_HEARING_DATE == adjournedDay)
            .orElseThrow(() -> new IllegalStateException("'Hearing adjournment when' is not present"));
    }

    public static boolean adjournedOnHearingDay(AsylumCase asylumCase) {
        return asylumCase
            .read(HEARING_ADJOURNMENT_WHEN, HearingAdjournmentDay.class)
            .map(adjournedDay -> ON_HEARING_DATE == adjournedDay)
            .orElseThrow(() -> new IllegalStateException("'Hearing adjournment when' is not present"));
    }

    public static boolean isAgeAssessmentAppeal(AsylumCase asylumCase) {
        return (asylumCase.read(APPEAL_TYPE, AppealType.class)).orElse(null) == AppealType.AG;
    }

    public static boolean isAcceleratedDetainedAppeal(AsylumCase asylumCase) {
        return (asylumCase.read(IS_ACCELERATED_DETAINED_APPEAL, YesOrNo.class)).orElse(NO) == YES;
    }

    public static boolean isAppellantInDetention(AsylumCase asylumCase) {
        return (asylumCase.read(APPELLANT_IN_DETENTION, YesOrNo.class)).orElse(NO) == YES;
    }

    public static boolean isAppealOutOfCountry(AsylumCase asylumCase) {
        return (asylumCase.read(APPEAL_OUT_OF_COUNTRY, YesOrNo.class)).orElse(NO) == YES;
    }

    public static boolean isAppellantsRepresentation(AsylumCase asylumCase) {
        return (asylumCase.read(APPELLANTS_REPRESENTATION, YesOrNo.class)).orElse(NO) == YES;
    }

    public static boolean isInternalCase(AsylumCase asylumCase) {
        return (asylumCase.read(IS_ADMIN, YesOrNo.class)).orElse(NO) == YES;
    }

    // This method uses the field isNotificationTurnedOff to check if
    // notification need to be sent, in scope of EJP transfer down cases.
    public static boolean isNotificationTurnedOff(AsylumCase asylumCase) {
        return (asylumCase.read(IS_NOTIFICATION_TURNED_OFF, YesOrNo.class)).orElse(NO) == YES;
    }

    public static String getAdaSuffix() {
        return "_ada";
    }

    public static boolean isAppealPaid(AsylumCase asylumCase) {
        return asylumCase.read(PAYMENT_STATUS, PaymentStatus.class).orElse(null) == PaymentStatus.PAID;
    }

    public static String getAfterHearingReqSuffix() {
        return "_afterHearingReq";
    }

    public static boolean isNabaEnabled(AsylumCase asylumCase) {
        return (asylumCase.read(IS_NABA_ENABLED, YesOrNo.class)).orElse(NO) == YES;
    }

    //Updated method to check if it is a LegalRep journey
    public static boolean isLegalRepJourney(AsylumCase asylumCase) {
        String legalRepName = asylumCase.read(LEGAL_REP_NAME, String.class).orElse("");
        return !legalRepName.isEmpty();
    }

    // This method uses the Source of Appeal value to check if it is EJP during Start Appeal event
    public static boolean sourceOfAppealEjp(AsylumCase asylumCase) {
        return (asylumCase.read(SOURCE_OF_APPEAL, SourceOfAppeal.class)).orElse(SourceOfAppeal.PAPER_FORM) == SourceOfAppeal.TRANSFERRED_FROM_UPPER_TRIBUNAL;
    }

    // This method uses the Source of Appeal value to check if it is a Rehydrated appeal during Start Appeal event
    public static boolean sourceOfAppealRehydratedAppeal(AsylumCase asylumCase) {
        return (asylumCase.read(SOURCE_OF_APPEAL, SourceOfAppeal.class)).orElse(SourceOfAppeal.PAPER_FORM) == SourceOfAppeal.REHYDRATED_APPEAL;
    }

    // This method uses the isRehydratedAppeal field which is set yes for Rehydrated appeals when a case is saved or no if paper form
    public static boolean isRehydratedAppeal(AsylumCase asylumCase) {
        return asylumCase.read(IS_REHYDRATED_APPEAL, YesOrNo.class).orElse(NO) == YES;
    }

    // This method uses the isEjp field which is set yes for EJP when a case is saved or no if paper form
    public static boolean isEjpCase(AsylumCase asylumCase) {
        return asylumCase.read(IS_EJP, YesOrNo.class).orElse(NO) == YES;
    }

    // This method uses the isLegallyRepresentedEjp field to check for Legally Represented EJP cases
    public static boolean isLegallyRepresentedEjpCase(AsylumCase asylumCase) {
        return asylumCase.read(IS_LEGALLY_REPRESENTED_EJP, YesOrNo.class).orElse(NO) == YES;
    }

    public static List<String> readJsonFileList(String filePath, String key) throws IOException {
        ClassPathResource fileResource = new ClassPathResource(filePath);
        try (InputStream file = fileResource.getInputStream()) {

            JsonNode rootNode = objectMapper.readTree(file);

            JsonNode listNode = rootNode.get(key);
            List<String> valueList = new ArrayList<>();

            if (listNode != null && listNode.isArray()) {
                Iterator<JsonNode> elements = listNode.values().iterator();
                while (elements.hasNext()) {
                    JsonNode element = elements.next();
                    valueList.add(element.asString());
                }
            }

            return valueList;
        }
    }

    public static boolean isCaseUsingLocationRefData(AsylumCase asylumCase) {
        return asylumCase.read(IS_CASE_USING_LOCATION_REF_DATA, YesOrNo.class)
            .map(yesOrNo -> yesOrNo.equals(YES))
            .orElse(false);
    }

    // Assigns value to the field that is used for searching cases from hearing centre
    public static void setSelectedHearingCentreRefDataField(AsylumCase asylumCase, String hearingCentreLabel) {
        asylumCase.write(SELECTED_HEARING_CENTRE_REF_DATA, hearingCentreLabel);
    }

    public static boolean isOnlyRemoteToRemoteHearingChannelUpdate(Callback<AsylumCase> callback) {
        AsylumCase asylumCase = callback.getCaseDetails().getCaseData();
        boolean currentHearingIsRemote = asylumCase.read(IS_REMOTE_HEARING, YesOrNo.class)
            .map(remote -> YES == remote).orElse(false);
        Optional<CaseDetails<AsylumCase>> caseDetailsBefore = callback.getCaseDetailsBefore();

        if (caseDetailsBefore.isPresent()) {
            AsylumCase asylumCaseBefore = caseDetailsBefore.get().getCaseData();
            boolean prevHearingIsRemote = asylumCaseBefore.read(IS_REMOTE_HEARING, YesOrNo.class)
                .map(remote -> YES == remote).orElse(false);

            return hearingCenterUnchanged(asylumCase, asylumCaseBefore)
                && hearingDateUnchanged(asylumCase, asylumCaseBefore)
                && prevHearingIsRemote && currentHearingIsRemote;
        } else {
            return false;
        }
    }

    private static boolean hearingCenterUnchanged(AsylumCase asylumCase, AsylumCase asylumCaseBefore) {

        HearingCentre prevHearingCentre = asylumCaseBefore
            .read(LIST_CASE_HEARING_CENTRE, HearingCentre.class).orElse(null);
        HearingCentre currentHearingCentre = asylumCase
            .read(LIST_CASE_HEARING_CENTRE, HearingCentre.class).orElse(null);

        return prevHearingCentre == currentHearingCentre;
    }

    private static boolean hearingDateUnchanged(AsylumCase asylumCase, AsylumCase asylumCaseBefore) {

        String prevHearingDate = asylumCaseBefore
            .read(LIST_CASE_HEARING_DATE, String.class).orElse("");
        String currentHearingDate = asylumCase.read(LIST_CASE_HEARING_DATE, String.class).orElse("");

        return prevHearingDate.equalsIgnoreCase(currentHearingDate);
    }

    public static boolean isRemissionExists(Optional<RemissionType> remissionType) {
        return remissionType.isPresent()
            && remissionType.get() != RemissionType.NO_REMISSION;
    }

    public static boolean isRemissionExistsAip(Optional<RemissionOption> remissionOption, Optional<HelpWithFeesOption> helpWithFeesOption, boolean isDlrmFeeRemissionFlag) {
        return isDlrmFeeRemissionFlag
            && ((remissionOption.isPresent() && remissionOption.get() != RemissionOption.NO_REMISSION)
            || (helpWithFeesOption.isPresent() && helpWithFeesOption.get() != WILL_PAY_FOR_APPEAL));
    }

    public static boolean isHelpWithFees(RemissionOption remissionOption, HelpWithFeesOption helpWithFeesOption) {
        return (remissionOption.equals(RemissionOption.I_WANT_TO_GET_HELP_WITH_FEES))
            || (remissionOption.equals(RemissionOption.NO_REMISSION) && helpWithFeesOption != WILL_PAY_FOR_APPEAL);
    }

    public static boolean outOfCountryDecisionTypeIsRefusalOfHumanRightsOrPermit(AsylumCase asylumCase) {
        return asylumCase.read(OUT_OF_COUNTRY_DECISION_TYPE, OutOfCountryDecisionType.class).map(
            value -> (List.of(REFUSAL_OF_HUMAN_RIGHTS, REFUSE_PERMIT).contains(value))).orElse(false);
    }

    public static boolean isEntryClearanceDecision(AsylumCase asylumCase) {
        return asylumCase.read(OOC_APPEAL_ADMIN_J, OutOfCountryCircumstances.class)
            .map(ENTRY_CLEARANCE_DECISION::equals)
            .orElse(false);
    }

    public static boolean isAdmin(AsylumCase asylumCase) {
        return (asylumCase.read(IS_ADMIN, YesOrNo.class)).orElse(NO) == YES;
    }

    public static boolean isAppellantInPersonManual(AsylumCase asylumCase) {
        return isAdmin(asylumCase) && isAppellantsRepresentation(asylumCase);
    }

    public static boolean hasAddedLegalRepDetails(AsylumCase asylumCase) {
        return (asylumCase.read(HAS_ADDED_LEGAL_REP_DETAILS, YesOrNo.class)).orElse(NO) == YES;
    }

    public static void clearRequestRemissionFields(AsylumCase asylumCase) {
        asylumCase.clear(LATE_REMISSION_TYPE);
        asylumCase.clear(REMISSION_CLAIM);
        asylumCase.clear(ASYLUM_SUPPORT_REFERENCE);
        asylumCase.clear(ASYLUM_SUPPORT_DOCUMENT);
        asylumCase.clear(LEGAL_AID_ACCOUNT_NUMBER);
        asylumCase.clear(SECTION17_DOCUMENT);
        asylumCase.clear(SECTION20_DOCUMENT);
        asylumCase.clear(HOME_OFFICE_WAIVER_DOCUMENT);
        asylumCase.clear(HELP_WITH_FEES_REFERENCE_NUMBER);
        asylumCase.clear(EXCEPTIONAL_CIRCUMSTANCES);
        asylumCase.clear(REMISSION_EC_EVIDENCE_DOCUMENTS);
    }

    public static void clearPreviousRemissionCaseFields(AsylumCase asylumCase) {
        final Optional<RemissionType> lateRemissionTypeOpt = asylumCase.read(LATE_REMISSION_TYPE, RemissionType.class);
        String remissionClaim = asylumCase.read(REMISSION_CLAIM, String.class).orElse("");

        if (lateRemissionTypeOpt.isPresent()) {

            switch (lateRemissionTypeOpt.get()) {
                case HO_WAIVER_REMISSION:
                    switch (remissionClaim) {
                        case "asylumSupport" -> {
                            clearLegalAidAccountNumberRemissionDetails(asylumCase);
                            clearSection17RemissionDetails(asylumCase);
                            clearSection20RemissionDetails(asylumCase);
                            clearHomeOfficeWaiverRemissionDetails(asylumCase);
                            clearHelpWithFeesRemissionDetails(asylumCase);
                            clearExceptionalCircumstancesRemissionDetails(asylumCase);
                            clearLocalAuthorityLetters(asylumCase);
                        }
                        case "legalAid" -> {
                            clearAsylumSupportRemissionDetails(asylumCase);
                            clearSection17RemissionDetails(asylumCase);
                            clearSection20RemissionDetails(asylumCase);
                            clearHomeOfficeWaiverRemissionDetails(asylumCase);
                            clearHelpWithFeesRemissionDetails(asylumCase);
                            clearExceptionalCircumstancesRemissionDetails(asylumCase);
                            clearLocalAuthorityLetters(asylumCase);
                        }
                        case "section17" -> {
                            clearAsylumSupportRemissionDetails(asylumCase);
                            clearLegalAidAccountNumberRemissionDetails(asylumCase);
                            clearSection20RemissionDetails(asylumCase);
                            clearHomeOfficeWaiverRemissionDetails(asylumCase);
                            clearHelpWithFeesRemissionDetails(asylumCase);
                            clearExceptionalCircumstancesRemissionDetails(asylumCase);
                        }
                        case "section20" -> {
                            clearAsylumSupportRemissionDetails(asylumCase);
                            clearLegalAidAccountNumberRemissionDetails(asylumCase);
                            clearSection17RemissionDetails(asylumCase);
                            clearHomeOfficeWaiverRemissionDetails(asylumCase);
                            clearHelpWithFeesRemissionDetails(asylumCase);
                            clearExceptionalCircumstancesRemissionDetails(asylumCase);
                        }
                        case "homeOfficeWaiver" -> {
                            clearAsylumSupportRemissionDetails(asylumCase);
                            clearLegalAidAccountNumberRemissionDetails(asylumCase);
                            clearSection17RemissionDetails(asylumCase);
                            clearSection20RemissionDetails(asylumCase);
                            clearHelpWithFeesRemissionDetails(asylumCase);
                            clearExceptionalCircumstancesRemissionDetails(asylumCase);
                            clearLocalAuthorityLetters(asylumCase);
                        }
                        default -> {
                            // do nothing
                        }
                    }
                    break;

                case HELP_WITH_FEES:
                    clearAsylumSupportRemissionDetails(asylumCase);
                    clearLegalAidAccountNumberRemissionDetails(asylumCase);
                    clearSection17RemissionDetails(asylumCase);
                    clearSection20RemissionDetails(asylumCase);
                    clearHomeOfficeWaiverRemissionDetails(asylumCase);
                    clearExceptionalCircumstancesRemissionDetails(asylumCase);
                    clearLocalAuthorityLetters(asylumCase);
                    break;

                case EXCEPTIONAL_CIRCUMSTANCES_REMISSION:
                    clearAsylumSupportRemissionDetails(asylumCase);
                    clearLegalAidAccountNumberRemissionDetails(asylumCase);
                    clearSection17RemissionDetails(asylumCase);
                    clearSection20RemissionDetails(asylumCase);
                    clearHomeOfficeWaiverRemissionDetails(asylumCase);
                    clearHelpWithFeesRemissionDetails(asylumCase);
                    clearLocalAuthorityLetters(asylumCase);
                    break;

                default:
                    break;
            }
        }
    }

    public static void clearPreviousRemissionCaseFieldsFromAip(AsylumCase asylumCase) {
        final Optional<RemissionOption> lateRemissionOptionOpt = asylumCase.read(REMISSION_OPTION, RemissionOption.class);
        if (lateRemissionOptionOpt.isPresent()) {
            switch (lateRemissionOptionOpt.get()) {
                case ASYLUM_SUPPORT_FROM_HOME_OFFICE -> {
                    clearLegalAidAccountNumberRemissionDetails(asylumCase);
                    clearSection17RemissionDetails(asylumCase);
                    clearSection20RemissionDetails(asylumCase);
                    clearHomeOfficeWaiverRemissionDetails(asylumCase);
                    clearHelpWithFeesRemissionDetails(asylumCase);
                    clearExceptionalCircumstancesRemissionDetails(asylumCase);
                    clearLocalAuthorityLetters(asylumCase);
                }
                case UNDER_18_GET_SUPPORT, PARENT_GET_SUPPORT -> {
                    clearAsylumSupportRemissionDetails(asylumCase);
                    clearLegalAidAccountNumberRemissionDetails(asylumCase);
                    clearHomeOfficeWaiverRemissionDetails(asylumCase);
                    clearHelpWithFeesRemissionDetails(asylumCase);
                    clearExceptionalCircumstancesRemissionDetails(asylumCase);
                }
                case FEE_WAIVER_FROM_HOME_OFFICE -> {
                    clearAsylumSupportRemissionDetails(asylumCase);
                    clearLegalAidAccountNumberRemissionDetails(asylumCase);
                    clearSection17RemissionDetails(asylumCase);
                    clearSection20RemissionDetails(asylumCase);
                    clearHelpWithFeesRemissionDetails(asylumCase);
                    clearExceptionalCircumstancesRemissionDetails(asylumCase);
                    clearLocalAuthorityLetters(asylumCase);
                }
                case I_WANT_TO_GET_HELP_WITH_FEES, NO_REMISSION -> {
                    if (isHelpWithFees(lateRemissionOptionOpt.get(), asylumCase.read(HELP_WITH_FEES_OPTION, HelpWithFeesOption.class).orElse(WILL_PAY_FOR_APPEAL))) {
                        clearAsylumSupportRemissionDetails(asylumCase);
                        clearLegalAidAccountNumberRemissionDetails(asylumCase);
                        clearSection17RemissionDetails(asylumCase);
                        clearSection20RemissionDetails(asylumCase);
                        clearHomeOfficeWaiverRemissionDetails(asylumCase);
                        clearExceptionalCircumstancesRemissionDetails(asylumCase);
                        clearLocalAuthorityLetters(asylumCase);
                    }
                }
                default -> {
                    // do nothing
                }
            }
        }
    }

    public static void clearRemissionDecisionFields(AsylumCase asylumCase) {
        asylumCase.clear(REMISSION_DECISION);
        asylumCase.clear(AMOUNT_REMITTED);
        asylumCase.clear(AMOUNT_LEFT_TO_PAY);
        asylumCase.clear(REMISSION_DECISION_REASON);
    }

    private static void clearAsylumSupportRemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(ASYLUM_SUPPORT_REFERENCE);
        asylumCase.clear(ASYLUM_SUPPORT_DOCUMENT);
        asylumCase.clear(ASYLUM_SUPPORT_REF_NUMBER);
    }

    private static void clearLegalAidAccountNumberRemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(LEGAL_AID_ACCOUNT_NUMBER);
    }

    private static void clearSection17RemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(SECTION17_DOCUMENT);
    }

    private static void clearSection20RemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(SECTION20_DOCUMENT);
    }

    private static void clearLocalAuthorityLetters(AsylumCase asylumCase) {
        asylumCase.clear(LOCAL_AUTHORITY_LETTERS);
    }

    private static void clearHomeOfficeWaiverRemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(HOME_OFFICE_WAIVER_DOCUMENT);
    }

    private static void clearHelpWithFeesRemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(HELP_WITH_FEES_REFERENCE_NUMBER);
        asylumCase.clear(HELP_WITH_FEES_REF_NUMBER);
    }

    private static void clearExceptionalCircumstancesRemissionDetails(AsylumCase asylumCase) {
        asylumCase.clear(EXCEPTIONAL_CIRCUMSTANCES);
        asylumCase.clear(REMISSION_EC_EVIDENCE_DOCUMENTS);
    }

    public static boolean appealHasRemissionOptionOrType(
        Optional<RemissionOption> remissionOption,
        Optional<HelpWithFeesOption> helpWithFeesOption,
        Optional<RemissionType> remissionType,
        Optional<RemissionType> lateRemissionType
    ) {
        return (remissionOption.isPresent() && remissionOption.get() != RemissionOption.NO_REMISSION)
            || (helpWithFeesOption.isPresent() && helpWithFeesOption.get() != WILL_PAY_FOR_APPEAL)
            || (remissionType.isPresent() && remissionType.get() != RemissionType.NO_REMISSION)
            || (lateRemissionType.isPresent() && lateRemissionType.get() != RemissionType.NO_REMISSION);
    }

    public static void setFeeRemissionTypeDetails(AsylumCase asylumCase) {
        Optional<RemissionType> lateRemissionTypeOpt = asylumCase.read(LATE_REMISSION_TYPE, RemissionType.class);
        String remissionClaim = asylumCase.read(REMISSION_CLAIM, String.class)
            .orElse("");

        if (lateRemissionTypeOpt.isPresent()) {
            RemissionType lateRemissionType = lateRemissionTypeOpt.get();
            asylumCase.write(REMISSION_TYPE, lateRemissionType);
            if (lateRemissionType == RemissionType.HO_WAIVER_REMISSION) {
                switch (remissionClaim) {
                    case "asylumSupport":
                        asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.ASYLUM_SUPPORT);
                        break;

                    case "legalAid":
                        asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.LEGAL_AID);
                        break;

                    case "section17":
                        asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.SECTION_17);
                        break;

                    case "section20":
                        asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.SECTION_20);
                        break;

                    case "homeOfficeWaiver":
                        asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.HO_WAIVER);
                        break;

                    default:
                        break;
                }
            } else if (lateRemissionType == RemissionType.HELP_WITH_FEES) {
                asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.HELP_WITH_FEES);
            } else if (lateRemissionType == RemissionType.EXCEPTIONAL_CIRCUMSTANCES_REMISSION) {
                asylumCase.write(FEE_REMISSION_TYPE, FeeRemissionType.EXCEPTIONAL_CIRCUMSTANCES);
            }
        }
    }

    public static boolean hasRepresentation(AsylumCase asylumCase) {
        Optional<OrganisationPolicy> localAuthorityPolicy = asylumCase.read(LOCAL_AUTHORITY_POLICY);
        return isRepJourney(asylumCase)
            && localAuthorityPolicy.isPresent()
            && localAuthorityPolicy.get().getOrganisation() != null
            && StringUtils.isNotBlank(localAuthorityPolicy.get().getOrganisation().getOrganisationID());
    }

    public static boolean hasUpdatedLegalRepFields(Callback<AsylumCase> callback) {
        AsylumCase asylumCase = callback.getCaseDetails().getCaseData();

        Optional<CaseDetails<AsylumCase>> caseDetailsBefore = callback.getCaseDetailsBefore();

        if (caseDetailsBefore.isPresent()) {
            AsylumCase asylumCaseBefore = caseDetailsBefore.get().getCaseData();

            return !asylumCaseBefore.read(LEGAL_REP_NAME).equals(asylumCase.read(LEGAL_REP_NAME))
                || !asylumCaseBefore.read(LEGAL_REP_FAMILY_NAME).equals(asylumCase.read(LEGAL_REP_FAMILY_NAME))
                || !asylumCaseBefore.read(LEGAL_REP_COMPANY).equals(asylumCase.read(LEGAL_REP_COMPANY))
                || !asylumCaseBefore.read(LEGAL_REPRESENTATIVE_EMAIL_ADDRESS).equals(asylumCase.read(LEGAL_REPRESENTATIVE_EMAIL_ADDRESS))
                || !asylumCaseBefore.read(LEGAL_REP_MOBILE_PHONE_NUMBER).equals(asylumCase.read(LEGAL_REP_MOBILE_PHONE_NUMBER));
        }
        return false;
    }

    public static void clearLegalRepFields(AsylumCase asylumCase) {
        asylumCase.clear(APPEAL_WAS_NOT_SUBMITTED_REASON);
        asylumCase.clear(APPEAL_NOT_SUBMITTED_REASON_DOCUMENTS);
        asylumCase.clear(LEGAL_REP_COMPANY_PAPER_J);
        asylumCase.clear(LEGAL_REP_GIVEN_NAME);
        asylumCase.clear(LEGAL_REP_FAMILY_NAME_PAPER_J);
        asylumCase.clear(LEGAL_REP_EMAIL);
        asylumCase.clear(LEGAL_REP_REF_NUMBER_PAPER_J);

        asylumCase.clear(LEGAL_REP_ADDRESS_U_K);
        asylumCase.clear(OOC_ADDRESS_LINE_1);
        asylumCase.clear(OOC_ADDRESS_LINE_2);
        asylumCase.clear(OOC_ADDRESS_LINE_3);
        asylumCase.clear(OOC_ADDRESS_LINE_4);
        asylumCase.clear(OOC_COUNTRY_LINE);
        asylumCase.clear(OOC_LR_COUNTRY_GOV_UK_ADMIN_J);
        asylumCase.clear(LEGAL_REP_HAS_ADDRESS);
    }

    public static boolean isPayLater(AsylumCase asylumCase) {
        boolean isAipJourney = HandlerUtils.isAipJourney(asylumCase);
        boolean isRepJourney = HandlerUtils.isRepJourney(asylumCase);
        String paAppealTypePaymentOption = asylumCase.read(PA_APPEAL_TYPE_PAYMENT_OPTION, String.class).orElse("");
        String paAppealTypeAipPaymentOption = asylumCase.read(PA_APPEAL_TYPE_AIP_PAYMENT_OPTION, String.class).orElse("");
        boolean isAipPayLater = isAipJourney && "payLater".equals(paAppealTypeAipPaymentOption);
        boolean isLRPayLater = isRepJourney && "payLater".equals(paAppealTypePaymentOption);
        return isAipPayLater || isLRPayLater;
    }

    public static Parties getParty(AsylumCase asylumCase) {
        return HandlerUtils.isAipJourney(asylumCase) ? Parties.APPELLANT : Parties.LEGAL_REPRESENTATIVE;
    }

    public static AsylumCase feeDirectionReminder(AsylumCase asylumCase, DirectionAppender directionAppender, DateProvider dateProvider, int paPayLaterDueDate, DirectionTag directionTag, String content) {
        Optional<List<IdValue<Direction>>> maybeDirections = asylumCase.read(DIRECTIONS);

        final List<IdValue<Direction>> existingDirections =
            maybeDirections.orElse(emptyList());

        List<IdValue<Direction>> allDirections =
            directionAppender.append(
                asylumCase,
                existingDirections,
                content,
                getParty(asylumCase),
                dateProvider
                    .now()
                    .plusDays(paPayLaterDueDate)
                    .toString(),
                directionTag
            );

        asylumCase.write(DIRECTIONS, allDirections);
        return asylumCase;
    }

    public static String getFeeAmount(AsylumCase asylumCase) {
        boolean decisionHearingFeeOption = asylumCase.read(DECISION_HEARING_FEE_OPTION, String.class).orElse("")
            .equals("decisionWithHearing");
        return decisionHearingFeeOption
            ? asylumCase.read(FEE_WITH_HEARING, String.class)
            .orElseThrow(() -> new IllegalStateException("Fee with hearing is not present"))
            : asylumCase.read(FEE_WITHOUT_HEARING, String.class)
            .orElseThrow(() -> new IllegalStateException("Fee without hearing is not present"));

    }

    // This method checks to see whether the appellant's personal details have been validated, using either the new  applications/v1/{id}
    // Home Office endpoint or the old  applicationStatus/getBySearchParameters  Home Office endpoint
    public static boolean hasAppellantDataBeenValidated(AsylumCase asylumCase) {
        // Evidence from new validation endpoint
        boolean validationDone = hasBeenValidatedNewHoApi(asylumCase);
        // Evidence from old validation endpoint
        boolean homeOfficeSearchStatusSuccess = asylumCase.read(HOME_OFFICE_SEARCH_STATUS, String.class)
            .map(status -> status.equals("SUCCESS")).orElse(false);
        return validationDone || homeOfficeSearchStatusSuccess;
    }

    // String encryption (for sensitive data)
    public static String encrypt(String textString, String homeOfficeSerialisedEncryptionKey) {
        String base64TextString = Base64.getEncoder().encodeToString(textString.getBytes(StandardCharsets.UTF_8));
        SecretKey key = CryptoUtils.createKey(homeOfficeSerialisedEncryptionKey);
        return CryptoUtils.encrypt(base64TextString, key);
    }

    // String decryption (for sensitive data)
    public static String decrypt(String encryptedString, String homeOfficeSerialisedEncryptionKey) {
        SecretKey key = CryptoUtils.createKey(homeOfficeSerialisedEncryptionKey);
        String base64TextString = CryptoUtils.decrypt(encryptedString, key);
        return new String(Base64.getDecoder().decode(base64TextString), StandardCharsets.UTF_8);
    }

    // Remove validation fields to force another request to the Home Office validation API
    public static void removeValidationFields(AsylumCase asylumCase) {
        asylumCase.remove(HOME_OFFICE_APPELLANT_API_RESPONSE_STATUS);
        asylumCase.remove(HOME_OFFICE_APPELLANT_CLAIM_DATE);
        asylumCase.remove(HOME_OFFICE_APPELLANT_DECISION_DATE);
        asylumCase.remove(HOME_OFFICE_APPELLANT_DECISION_LETTER_DATE);
        asylumCase.remove(HOME_OFFICE_APPELLANTS);
        asylumCase.remove(HOME_OFFICE_APPELLANTS_SERIALISED_INTERNAL_USE_ONLY);
        asylumCase.remove(HAS_BEEN_VALIDATED_BY_NEW_HOME_OFFICE_API);
    }

    public static boolean hasBeenValidatedNewHoApi(AsylumCase asylumCase) {
        return asylumCase.read(HAS_BEEN_VALIDATED_BY_NEW_HOME_OFFICE_API, YesOrNo.class)
            .orElse(NO).equals(YES);
    }

    public static void setSponsorDetailsFromNlrIfSame(AsylumCase asylumCase) {
        boolean isSponsorSameAsNlr = asylumCase.read(IS_SPONSOR_SAME_AS_NLR, YesOrNo.class).orElse(YesOrNo.NO)
            .equals(YesOrNo.YES);
        PartyIdService.setSponsorPartyId(asylumCase);
        if (isSponsorSameAsNlr) {
            NonLegalRepDetails nlrDetails = asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
                .orElseThrow(() -> new IllegalStateException("Non-legal representative details are not present"));
            nlrDetails.setAddress(null);
            asylumCase.write(NLR_DETAILS, nlrDetails);
            String givenNames = nlrDetails.getGivenNames();
            if (givenNames != null) {
                asylumCase.write(SPONSOR_GIVEN_NAMES, givenNames);
            }
            String familyName = nlrDetails.getFamilyName();
            if (familyName != null) {
                asylumCase.write(SPONSOR_FAMILY_NAME, familyName);
            }
            AddressUk addressUk = nlrDetails.getAddressUk();
            if (addressUk != null) {
                asylumCase.write(SPONSOR_ADDRESS, addressUk);
                asylumCase.write(SPONSOR_ADDRESS_FOR_DISPLAY, addressUk.toDisplay());
            }
            String nameForDisplay = givenNames != null && familyName != null ? (givenNames + " " + familyName).replaceAll("\\s+", " ").trim() : null;
            if (nameForDisplay != null) {
                asylumCase.write(SPONSOR_NAME_FOR_DISPLAY, nameForDisplay);
            }
            String email = nlrDetails.getEmailAddress();
            if (email != null) {
                asylumCase.write(SPONSOR_EMAIL, email);
                asylumCase.write(SPONSOR_CONTACT_PREFERENCE, ContactPreference.WANTS_EMAIL);
            }
            String phoneNumber = nlrDetails.getPhoneNumber();
            if (phoneNumber != null) {
                asylumCase.write(SPONSOR_MOBILE_NUMBER, phoneNumber);
            }
            if (email != null && phoneNumber != null) {
                String idamId = nlrDetails.getIdamId();
                Subscriber newSubscriber = new Subscriber(SubscriberType.SUPPORTER, email, YES, phoneNumber, NO);
                asylumCase.write(SPONSOR_SUBSCRIPTIONS, List.of(new IdValue<>(idamId == null
                    ? UUID.randomUUID().toString() : idamId, newSubscriber)));
            }
            asylumCase.write(SPONSOR_AUTHORISATION, YesOrNo.YES);
        } else if (asylumCase.read(HAS_NON_LEGAL_REP, YesOrNo.class).orElse(YesOrNo.NO).equals(YES)) {
            NonLegalRepDetails nlrDetails = asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
                .orElseThrow(() -> new IllegalStateException("Non-legal representative details are not present"));
            nlrDetails.setAddressUk(null);
            asylumCase.write(NLR_DETAILS, nlrDetails);
        } else {
            clearNlrFields(asylumCase);
        }
    }

    public static void clearNlrFields(AsylumCase asylumCase) {
        asylumCase.clear(NLR_DETAILS);
        asylumCase.clear(JOIN_APPEAL_PIN);
        asylumCase.clear(IS_SPONSOR_SAME_AS_NLR);
        asylumCase.clear(HAS_NON_LEGAL_REP_JOINED);
        updateSubscriptionsForNlr(asylumCase);
    }

    public static void updateSubscriptionsForNlr(AsylumCase asylumCase) {
        if (!hasNlrEmailChanged(asylumCase)) {
            return;
        }

        String nlrIdamId = asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
            .map(NonLegalRepDetails::getIdamId)
            .orElse(null);
        Optional<List<IdValue<Subscriber>>> subscribers = asylumCase.read(SUBSCRIPTIONS);
        List<IdValue<Subscriber>> mutableSubscribers = new ArrayList<>(subscribers.orElse(emptyList()).stream()
            .filter(subscriber -> subscriber.getValue().getSubscriber() != SubscriberType.SUPPORTER)
            .toList());
        if (nlrIdamId != null && asylumCase.read(HAS_NON_LEGAL_REP, YesOrNo.class).orElse(YesOrNo.NO).equals(YES)) {
            NonLegalRepDetails nlrDetails = asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
                .orElseThrow(() -> new IllegalStateException("Non-legal representative details are not present"));
            mutableSubscribers.add(new IdValue<>(nlrIdamId, new Subscriber(SubscriberType.SUPPORTER,
                nlrDetails.getEmailAddress(), YES, nlrDetails.getPhoneNumber(), NO)));
        }
        asylumCase.write(SUBSCRIPTIONS, mutableSubscribers);
    }

    private static boolean hasNlrEmailChanged(AsylumCase asylumCase) {
        String nlrEmail = asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
            .map(NonLegalRepDetails::getEmailAddress)
            .orElse(null);

        Optional<List<IdValue<Subscriber>>> subscribers = asylumCase.read(SUBSCRIPTIONS);
        String existingSubscriptionEmail = subscribers.orElse(List.of()).stream()
            .filter(sub -> sub.getValue().getSubscriber() == SubscriberType.SUPPORTER)
            .map(sub -> sub.getValue().getEmail())
            .findFirst()
            .orElse(null);

        return !Objects.equals(nlrEmail, existingSubscriptionEmail);
    }

    public static boolean hasActiveNlr(AsylumCase asylumCase) {
        return asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
            .map(NonLegalRepDetails::getIdamId)
            .isPresent();
    }

    public static boolean nlrAttendingHearing(AsylumCase asylumCase) {
        return asylumCase.read(NLR_ATTENDING, YesOrNo.class).orElse(NO).equals(YES)
            || asylumCase.read(NLR_ATTENDING_OUTSIDE_UK, YesOrNo.class).orElse(NO).equals(YES);
    }

    public static String getNlrFullName(AsylumCase asylumCase) {
        return asylumCase.read(NLR_DETAILS, NonLegalRepDetails.class)
            .filter(nlr -> nlr.getGivenNames() != null && nlr.getFamilyName() != null)
            .map(nlr -> nlr.getGivenNames() + " " + nlr.getFamilyName())
            .orElseThrow(() -> new IllegalStateException("Non-legal representative name is not present"));
    }

    public static String getUanOrGwf(AsylumCase asylumCase) {
        // Retrieve the UAN or GWF from the case record
        return asylumCase
            .read(HOME_OFFICE_REFERENCE_NUMBER, String.class)
            .orElse(asylumCase.read(GWF_REFERENCE_NUMBER, String.class).orElse(""));
    }

    public static boolean isDecisionWithHearing(AsylumCase asylumCase) {
        AppealType appealType = asylumCase.read(APPEAL_TYPE, AppealType.class).orElse(null);
        return switch (appealType) {
            case PA, EA, EU, HU -> asylumCase.read(DECISION_HEARING_FEE_OPTION, String.class)
                .orElse("")
                .equals("decisionWithHearing");
            case RP, DC -> asylumCase.read(RP_DC_APPEAL_HEARING_OPTION, String.class)
                .orElse("")
                .equals("decisionWithHearing");
            case null, default -> throw new IllegalStateException("Appeal type is not present");
        };
    }

    public static PreSubmitCallbackResponse<AsylumCase> validateHomeOfficeReference(
        Callback<AsylumCase> callback, AsylumCase asylumCase, String homeOfficeReferenceNumber, HomeOfficeReferenceService homeOfficeReferenceService) {

        PreSubmitCallbackResponse<AsylumCase> response = new PreSubmitCallbackResponse<>(asylumCase);
        boolean isAdmin = callback.getEvent().equals(Event.EDIT_APPELLANT_PERSONAL_DATA) || isAdmin(asylumCase);

        if (!isWellFormedHomeOfficeReference(homeOfficeReferenceNumber)) {
            response.addError(getInvalidHomeOfficeReference(isAdmin));
        } else if (!isRealHomeOfficeCaseNumber(homeOfficeReferenceNumber, callback, homeOfficeReferenceService)) {
            // An error occurred - display a suitable message to the user
            response.addError(
                asylumCase.read(HOME_OFFICE_APPELLANT_API_RESPONSE_STATUS, HomeOfficeApiResponseStatusType.class)
                    .orElse(HomeOfficeApiResponseStatusType.UNKNOWN)
                    .getUserFacingErrorText(homeOfficeReferenceNumber, callback.getEvent().equals(Event.SUBMIT_APPEAL), isAdmin)
            );
        }
        return response;
    }

    public static PreSubmitCallbackResponse<AsylumCase> validateName(
        Callback<AsylumCase> callback, AsylumCase asylumCase, String homeOfficeReferenceNumber, HomeOfficeReferenceService homeOfficeReferenceService) {

        return validateBiographicDetails(callback, asylumCase, homeOfficeReferenceNumber, true, true, homeOfficeReferenceService);
    }

    public static PreSubmitCallbackResponse<AsylumCase> validateNameAndDateOfBirth(
        Callback<AsylumCase> callback, AsylumCase asylumCase, String homeOfficeReferenceNumber, boolean shouldRevalidate, HomeOfficeReferenceService homeOfficeReferenceService) {

        return validateBiographicDetails(callback, asylumCase, homeOfficeReferenceNumber, false, shouldRevalidate, homeOfficeReferenceService);
    }

    private static PreSubmitCallbackResponse<AsylumCase> validateBiographicDetails(
        Callback<AsylumCase> callback, AsylumCase asylumCase, String homeOfficeReferenceNumber, boolean nameOnly, boolean shouldRevalidate, HomeOfficeReferenceService homeOfficeReferenceService) {
        PreSubmitCallbackResponse<AsylumCase> response = new PreSubmitCallbackResponse<>(asylumCase);

        if (shouldRevalidate) {
            asylumCase.clear(HOME_OFFICE_APPELLANTS_SERIALISED_INTERNAL_USE_ONLY);
        }

        boolean match = nameOnly ? isMatchingName(homeOfficeReferenceNumber, asylumCase, callback, homeOfficeReferenceService)
            : isMatchingNameAndDob(homeOfficeReferenceNumber, asylumCase, callback, homeOfficeReferenceService);

        if (!match) {
            // Check whether an error occurred or if there just wasn't a match
            HomeOfficeApiResponseStatusType responseStatus =
                asylumCase.read(HOME_OFFICE_APPELLANT_API_RESPONSE_STATUS, HomeOfficeApiResponseStatusType.class)
                    .orElse(HomeOfficeApiResponseStatusType.UNKNOWN);
            String errorMessage = "";
            boolean isOnSubmit = callback.getEvent() == Event.SUBMIT_APPEAL;
            boolean isAdmin = callback.getEvent().equals(Event.EDIT_APPELLANT_PERSONAL_DATA) || isAdmin(asylumCase);
            if (responseStatus.equals(HomeOfficeApiResponseStatusType.OK)) {
                errorMessage = getMismatchErrorMessage(homeOfficeReferenceNumber, shouldRevalidate, isOnSubmit, isAdmin);
                // Log this - if it happens repeatedly, that's suspicious
                log.info("The details provided did not match the Home Office biographic data retrieved for case with reference ID {}.", homeOfficeReferenceNumber);
            } else {
                // This shouldn't happen as the Home Office API ought not to have been called, since the data has already
                // been retrieved from the Home Office. But we'll check for it anyway just in case something unexpected has happened.
                errorMessage = responseStatus.getUserFacingErrorText(homeOfficeReferenceNumber, isOnSubmit, isAdmin);
            }
            response.addError(errorMessage);
        }
        return response;
    }

    public static PreSubmitCallbackResponse<AsylumCase> validateAllDetails(
        Callback<AsylumCase> callback, AsylumCase asylumCase, String homeOfficeReferenceNumber, HomeOfficeReferenceService homeOfficeReferenceService) {
        PreSubmitCallbackResponse<AsylumCase> response = validateHomeOfficeReference(callback, asylumCase, homeOfficeReferenceNumber, homeOfficeReferenceService);
        response.addErrors(validateNameAndDateOfBirth(callback, asylumCase, homeOfficeReferenceNumber, false, homeOfficeReferenceService).getErrors());
        return response;
    }

    public static String getMismatchErrorMessage(String homeOfficeReferenceNumber, boolean shouldRevalidate, boolean isOnSubmit, boolean isAdmin) {
        if (isOnSubmit) {
            return "The information given does not match the details held by the Home Office for reference number " +
                homeOfficeReferenceNumber +
                ". You should edit the appeal and enter the HO reference and appellant's name exactly as they appear" +
                " on the decision letter so that we can verify them. These can often be found in the 'How to appeal' " +
                "section. Please also check if the appellant's date of birth is correct.";
        }
        return "The information entered does not match the details held by the Home Office for reference number " +
            homeOfficeReferenceNumber +
            ". You should enter the " + (shouldRevalidate ? "" : "appellant's ") +
            "details exactly as they appear on the decision letter, so that we can verify them." +
            " These details can often be found in the 'How to appeal' section. " + getUserErrorHelpText(isAdmin);
    }

    public static boolean isWellFormedHomeOfficeReference(String hoReference) {
        return hoReference != null && (HOME_OFFICE_REF_PATTERN.matcher(hoReference).matches() || GWF_PATTERN.matcher(hoReference).matches());
    }

    public static boolean isGwfReference(String hoReference) {
        return hoReference != null && GWF_PATTERN.matcher(hoReference).matches();
    }

    public static boolean isGwfReferenceAndOoc(AsylumCase asylumCase) {
        boolean isOoc = asylumCase.read(APPELLANT_IN_UK, YesOrNo.class).orElse(YesOrNo.YES).isNo();
        final String homeOfficeReferenceNumber = HandlerUtils.getUanOrGwf(asylumCase);

        return isGwfReference(homeOfficeReferenceNumber) && isOoc;
    }

    public static boolean isRealHomeOfficeCaseNumber(String hoReference, Callback<AsylumCase> callback, HomeOfficeReferenceService homeOfficeReferenceService) {
        List<IdValue<HomeOfficeAppellant>> homeOfficeAppellants = homeOfficeReferenceService.getHomeOfficeReferenceData(hoReference, callback);
        return !homeOfficeAppellants.isEmpty();
    }

    public static boolean isMatchingName(String hoReference, AsylumCase asylumCase, Callback<AsylumCase> callback, HomeOfficeReferenceService homeOfficeReferenceService) {
        // Check for a match on the first and last names only (no middle names or initials).
        // This is triggered from CUI because the names are on a separate page to the date of birth.
        if (hoReference == null) {
            return false;
        } else {
            // Retrieve appellant data objects
            final List<HomeOfficeAppellant> homeOfficeAppellantDataObjects = retrieveHomeOfficeAppellantDOs(hoReference, callback, homeOfficeReferenceService);
            // Retrieve information currently entered (for comparison).
            String appellantFamilyName = asylumCase.read(APPELLANT_FAMILY_NAME, String.class).orElse("");
            String appellantGivenNames = asylumCase.read(APPELLANT_GIVEN_NAMES, String.class).orElse("");
            // Loop through the Home Office appellants (usually just one) and see if one of them has details matching those entered.
            return homeOfficeAppellantDataObjects.stream().anyMatch(homeOfficeAppellant ->
                matchesName(homeOfficeAppellant.getFamilyName(), appellantFamilyName, false) &&
                    matchesName(homeOfficeAppellant.getGivenNames(), appellantGivenNames, true));
        }
    }

    public static boolean isMatchingNameAndDob(String hoReference, AsylumCase asylumCase, Callback<AsylumCase> callback, HomeOfficeReferenceService homeOfficeReferenceService) {
        // Note: even if we have already found a match for the name(s), we must do so again here to ensure that for multi-person
        // applications we don't match the date of birth for a different person than the one we matched the names for.
        // This happens in CUI because the names are on a separate page to the date of birth.
        if (hoReference == null) {
            return false;
        } else {
            // Retrieve appellant data objects
            final List<HomeOfficeAppellant> homeOfficeAppellantDataObjects = retrieveHomeOfficeAppellantDOs(hoReference, callback, homeOfficeReferenceService);
            // Retrieve information currently entered (for comparison).
            String appellantFamilyName = asylumCase.read(APPELLANT_FAMILY_NAME, String.class).orElse("");
            String appellantGivenNames = asylumCase.read(APPELLANT_GIVEN_NAMES, String.class).orElse("");
            String appellantDateOfBirth = asylumCase.read(APPELLANT_DATE_OF_BIRTH, String.class).orElse("");
            // Loop through the Home Office appellants (usually just one) and see if one of them has details matching those entered.
            return homeOfficeAppellantDataObjects.stream().anyMatch(homeOfficeAppellant ->
                matchesName(homeOfficeAppellant.getFamilyName(), appellantFamilyName, false) &&
                    matchesName(homeOfficeAppellant.getGivenNames(), appellantGivenNames, true) &&
                    matchesDateOfBirth(homeOfficeAppellant.getDateOfBirth(), appellantDateOfBirth));
        }
    }

    private static List<HomeOfficeAppellant> retrieveHomeOfficeAppellantDOs(String hoReference, Callback<AsylumCase> callback, HomeOfficeReferenceService homeOfficeReferenceService) {
        List<IdValue<HomeOfficeAppellant>> homeOfficeAppellants = homeOfficeReferenceService.getHomeOfficeReferenceData(hoReference, callback);
        if (homeOfficeAppellants.isEmpty()) {
            // This should not have happened - we should always have at least one appellant from the Home Office by this point. Log an error.
            log.error(
                "No appellants returned from the Home Office for reference number {} although it appeared to match a record in Atlas.",
                hoReference);
            return List.of();
        }
        // Extract and return appellants
        return homeOfficeAppellants
            .stream()
            .map(IdValue::getValue)
            .collect(Collectors.toList());
    }

    private static boolean matchesName(String homeOfficeName, String appellantName, boolean firstWordOnly) {
        if (homeOfficeName == null || appellantName == null) {
            return false;
        }
        return normaliseName(homeOfficeName, firstWordOnly).equals(normaliseName(appellantName, firstWordOnly));
    }

    public static String normaliseName(String name, boolean firstWordOnly) {
        if (name == null) {
            return "";
        }

        // Step 1: Normalise spaces and convert to lowercase
        String normalised = name.trim().toLowerCase().replaceAll("\\s+", " ");

        // Step 1.5 (if specified): Take only the first word (to avoid checking middle names)
        if (firstWordOnly && normalised.contains(" ")) {
            normalised = normalised.substring(0, normalised.indexOf(" "));
        }

        // Step 2: Normalise to NFD (decomposed form) to separate base characters from
        // diacritical marks
        normalised = Normalizer.normalize(normalised, Normalizer.Form.NFD);

        // Step 3: Remove diacritical marks (accents, etc.)
        return normalised.replaceAll("\\p{M}", "");
    }

    private static boolean matchesDateOfBirth(String homeOfficeDob, String appellantDob) {
        if (homeOfficeDob == null || appellantDob == null) {
            return false;
        }
        return homeOfficeDob.trim().equals(appellantDob.trim());
    }

    public static String getPpNumberFromHomeOfficeAppellants(AsylumCase asylumCase) {
        Optional<List<IdValue<HomeOfficeAppellant>>> homeOfficeAppellants = asylumCase.read(HOME_OFFICE_APPELLANTS);
        String appellantGivenNames = asylumCase.read(APPELLANT_GIVEN_NAMES, String.class).orElse("");
        String appellantFamilyName = asylumCase.read(APPELLANT_FAMILY_NAME, String.class).orElse("");
        String appellantDateOfBirth = asylumCase.read(APPELLANT_DATE_OF_BIRTH, String.class).orElse("");
        return homeOfficeAppellants.orElse(emptyList()).stream()
            .map(IdValue::getValue)
            .filter(appellant -> matchesName(appellant.getGivenNames(), appellantGivenNames, true)
                && matchesName(appellant.getFamilyName(), appellantFamilyName, false)
                && matchesDateOfBirth(appellant.getDateOfBirth(), appellantDateOfBirth)
                && appellant.getPp() != null && !appellant.getPp().isBlank())
            .findFirst()
            .map(HomeOfficeAppellant::getPp)
            .orElse(null);
    }

    public static boolean shouldValidateEditPersonalData(Callback<AsylumCase> callback) {
        AsylumCase asylumCase = callback.getCaseDetails().getCaseData();
        return callback.getEvent().equals(Event.EDIT_APPELLANT_PERSONAL_DATA)
            && asylumCase.read(HAS_BEEN_VALIDATED_BY_NEW_HOME_OFFICE_API, YesOrNo.class)
            .orElse(YesOrNo.NO) == YesOrNo.YES;
    }

    public static PreSubmitCallbackResponse<AsylumCase> handle24wValidity(Callback<AsylumCase> callback,
                                                                          LocalDate stf24wLiveDate) {
        AsylumCase asylumCase = callback.getCaseDetails().getCaseData();
        PreSubmitCallbackResponse<AsylumCase> response = new PreSubmitCallbackResponse<>(asylumCase);

        State effectiveState = getEffectiveState(callback, asylumCase);
        if (!supportedAdd24wFlagStates.contains(effectiveState)) {
            response.addError("This event cannot be run on this case at this time");
        }

        if (!caseReceivedAfterLive(asylumCase, stf24wLiveDate)) {
            String errorMessage = "This event cannot be run on a case created before " + stf24wLiveDate.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            response.addError(errorMessage);
        }
        if (isAppellantInDetention(asylumCase)) {
            String errorMessage = "This event cannot be run on a detained case";
            response.addError(errorMessage);
        }
        if (isAppealOutOfCountry(asylumCase)) {
            String errorMessage = "This event cannot be run on an out of country case";
            response.addError(errorMessage);
        }

        return response;
    }

    public static boolean caseReceivedAfterLive(AsylumCase asylumCase, LocalDate stf24wLiveDate) {
        Optional<String> tribunalReceivedDate = asylumCase.read(TRIBUNAL_RECEIVED_DATE);
        Optional<String> appealSubmissionDate = asylumCase.read(APPEAL_SUBMISSION_DATE);

        return (tribunalReceivedDate.isPresent() && !LocalDate.parse(tribunalReceivedDate.get()).isBefore(stf24wLiveDate))
            || (tribunalReceivedDate.isEmpty() && appealSubmissionDate.isPresent() && !LocalDate.parse(appealSubmissionDate.get()).isBefore(stf24wLiveDate));
    }

    public static AsylumCaseFieldDefinition determineQueryCollection(AsylumCase asylumCase) {
        if (isRepJourney(asylumCase)) {
            return AsylumCaseFieldDefinition.QM_LEGAL_REPRESENTATIVE_QUERIES;
        } else {
            return AsylumCaseFieldDefinition.QM_CITIZEN_QUERIES;
        }
    }
}
