package uk.gov.hmcts.reform.iacaseapi.domain.handlers.postsubmit.editdocs;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCase;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.AsylumCaseFieldDefinition;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.HasDocument;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.IdValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class EditDocsAuditService {
    public List<String> getUpdatedAndDeletedDocIdsForGivenField(AsylumCase asylumCase, AsylumCase asylumCaseBefore,
                                                                AsylumCaseFieldDefinition field) {
        List<IdValue<HasDocument>> doc = getDocField(asylumCase, field);
        List<IdValue<HasDocument>> docBefore = getDocField(asylumCaseBefore, field);
        log.info("doc [{}]", doc);
        log.info("docBefore [{}]", docBefore);
        docBefore.removeAll(doc);
        List<String> docIds = new ArrayList<>();
        docBefore.forEach(d -> docIds.add(getIdFromDocUrl(d.getValue().getDocument().getDocumentUrl())));
        log.info("docIds [{}]", docIds);
        return docIds;
    }

    public List<String> getUpdatedAndDeletedDocNamesForGivenField(AsylumCase asylumCase, AsylumCase asylumCaseBefore,
                                                                  AsylumCaseFieldDefinition field) {
        List<IdValue<HasDocument>> doc = getDocField(asylumCase, field);
        List<IdValue<HasDocument>> docBefore = getDocField(asylumCaseBefore, field);
        docBefore.removeAll(doc);
        List<String> docNames = new ArrayList<>();
        docBefore.forEach(d -> docNames.add(d.getValue().getDocument().getDocumentFilename()));
        return docNames;
    }

    public static String getIdFromDocUrl(String documentUrl) {
        String regexToGetStringFromTheLastForwardSlash = "([^/]+$)";
        Pattern pattern = Pattern.compile(regexToGetStringFromTheLastForwardSlash);
        Matcher matcher = pattern.matcher(documentUrl);
        if (matcher.find()) {
            return matcher.group();
        }
        return documentUrl;
    }

    private List<IdValue<HasDocument>> getDocField(AsylumCase asylumCase, AsylumCaseFieldDefinition field) {
        return asylumCase.<List<IdValue<HasDocument>>>read(field).orElse(Collections.emptyList());
    }

    public List<String> getUploadedOrGeneratedDocNamesForGivenField(AsylumCase asylumCase, AsylumCase asylumCaseBefore,
                                                                    AsylumCaseFieldDefinition field) {
        List<IdValue<HasDocument>> doc = getDocField(asylumCase, field);
        if (asylumCaseBefore != null) {
            List<IdValue<HasDocument>> docBefore = getDocField(asylumCaseBefore, field);
            doc.removeAll(docBefore);
        }
        List<String> docNames = new ArrayList<>();
        doc.forEach(d -> docNames.add(d.getValue().getDocument().getDocumentFilename()));
        return docNames;
    }
}
