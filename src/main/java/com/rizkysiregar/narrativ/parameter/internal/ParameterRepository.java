package com.rizkysiregar.narrativ.parameter.internal;

import com.rizkysiregar.narrativ.parameter.internal.ParameterEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ParameterRepository extends JpaRepository<ParameterEntity, Long>, JpaSpecificationExecutor<ParameterEntity> {

    boolean existsByParamKey(String paramKey);


    Optional<ParameterEntity> findByParamKey(String paramKey);

    List<ParameterEntity> findByParamKeyStartingWith(String prefix);
}
