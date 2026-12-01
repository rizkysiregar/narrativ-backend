package com.rizkysiregar.narrativ.parameter.internal;

import com.rizkysiregar.narrativ.parameter.ParameterQueries;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.stream.Collectors;

/** The parameter module's read API on top of its repository. */
@Service
@RequiredArgsConstructor
class ParameterQueriesImpl implements ParameterQueries {

    private final ParameterRepository parameterRepository;

    @Override
    public Map<String, String> valuesByKeyPrefix(String prefix) {
        return parameterRepository.findByParamKeyStartingWith(prefix).stream()
                .collect(Collectors.toMap(ParameterEntity::getParamKey, ParameterEntity::getParamValue));
    }
}
