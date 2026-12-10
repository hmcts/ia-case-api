package uk.gov.hmcts.reform.iacaseapi.domain.entities;

import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import uk.gov.hmcts.reform.iacaseapi.domain.entities.ccd.field.IdValue;

import java.util.List;

import static java.util.Objects.requireNonNull;

@EqualsAndHashCode
@ToString
@Data
public class StatutoryTimeframe24Weeks {

    private List<IdValue<StatutoryTimeframe24WeeksHistory>> history;
    private HomeOfficeStatutoryTimeframe homeOfficeResponse;

    @JsonCreator
    private StatutoryTimeframe24Weeks() {
    }

    public StatutoryTimeframe24Weeks(
        List<IdValue<StatutoryTimeframe24WeeksHistory>> history,
        HomeOfficeStatutoryTimeframe homeOfficeResponse
    ) {
        this.history = requireNonNull(history);
        this.homeOfficeResponse = homeOfficeResponse;
    }

    public List<IdValue<StatutoryTimeframe24WeeksHistory>> getHistory() {
        return requireNonNull(history);
    }

    public HomeOfficeStatutoryTimeframe getHomeOfficeResponse() {
        return homeOfficeResponse;
    }

}
