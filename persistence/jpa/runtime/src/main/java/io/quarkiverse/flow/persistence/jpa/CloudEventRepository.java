package io.quarkiverse.flow.persistence.jpa;

import java.util.Collection;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;

@ApplicationScoped
public class CloudEventRepository implements PanacheRepositoryBase<CloudEventEntity, String> {

    public Collection<CloudEventEntity> findByRegId(Collection<String> regIds) {
        return find("regId in ?1 and processedFlag != true", regIds).withLock(LockModeType.PESSIMISTIC_WRITE).list();
    }

    public void setProcessed(Collection<String> ids) {
        update("processedFlag = true where id in ?1", ids);
    }

    public void clearProcessed(Set<String> regIds) {
        update("regId in ?1 and processedFlag = false", regIds);
    }

    public void deleteByIds(Collection<String> values) {
        delete("id in ?1", values);
    }
}
