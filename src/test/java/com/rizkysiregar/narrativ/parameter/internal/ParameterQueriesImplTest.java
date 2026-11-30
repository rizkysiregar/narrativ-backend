package com.rizkysiregar.narrativ.parameter.internal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParameterQueriesImplTest {

    @Mock
    private ParameterRepository parameterRepository;

    @InjectMocks
    private ParameterQueriesImpl queries;

    @Test
    void answersTheValuesOfEveryParameterWithTheKeyPrefixByKey() {
        when(parameterRepository.findByParamKeyStartingWith("feed.ranking."))
                .thenReturn(List.of(new ParameterEntity("feed.ranking.window_days", "3"),
                        new ParameterEntity("feed.ranking.max_per_author", "2")));

        assertThat(queries.valuesByKeyPrefix("feed.ranking."))
                .isEqualTo(Map.of("feed.ranking.window_days", "3", "feed.ranking.max_per_author", "2"));
    }

    @Test
    void noParameterWithThePrefixMeansNoValues() {
        when(parameterRepository.findByParamKeyStartingWith("nothing.")).thenReturn(List.of());

        assertThat(queries.valuesByKeyPrefix("nothing.")).isEmpty();
    }
}
