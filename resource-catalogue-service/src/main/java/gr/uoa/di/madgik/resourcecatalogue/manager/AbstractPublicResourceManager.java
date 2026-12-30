package gr.uoa.di.madgik.resourcecatalogue.manager;

import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.registry.domain.HighlightedResult;
import gr.uoa.di.madgik.registry.domain.Paging;
import gr.uoa.di.madgik.registry.exception.ResourceNotFoundException;
import gr.uoa.di.madgik.registry.service.GenericResourceService;
import gr.uoa.di.madgik.registry.service.SearchService;
import gr.uoa.di.madgik.resourcecatalogue.domain.Bundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.pids.PidIssuer;
import gr.uoa.di.madgik.resourcecatalogue.utils.FacetLabelService;
import gr.uoa.di.madgik.resourcecatalogue.utils.JmsService;
import gr.uoa.di.madgik.resourcecatalogue.utils.ObjectUtils;
import org.apache.commons.lang3.NotImplementedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;

public abstract class AbstractPublicResourceManager<T extends Bundle>
        implements gr.uoa.di.madgik.resourcecatalogue.service.PublicResourceService<T> {

    private static final Logger logger = LoggerFactory.getLogger(AbstractPublicResourceManager.class);

    protected final GenericResourceService genericResourceService;
    private final JmsService jmsService;
    private final PidIssuer pidIssuer;
    private final FacetLabelService facetLabelService;

    @Value("${pid.service.enabled}")
    private boolean pidServiceEnabled;

    protected abstract String getResourceTypeName();

    protected AbstractPublicResourceManager(GenericResourceService genericResourceService,
                                            JmsService jmsService,
                                            PidIssuer pidIssuer,
                                            FacetLabelService facetLabelService) {
        this.genericResourceService = genericResourceService;
        this.jmsService = jmsService;
        this.pidIssuer = pidIssuer;
        this.facetLabelService = facetLabelService;
    }

    @Override
    public T get(String id) {
        return genericResourceService.get(
                getResourceTypeName(),
                new SearchService.KeyValue("resource_internal_id", id),
                new SearchService.KeyValue("published", "true")
        );
    }

    @Override
    public T get(String id, String catalogueId) {
        if (catalogueId != null && !catalogueId.isBlank()) {
            return genericResourceService.get(getResourceTypeName(),
                    new SearchService.KeyValue("resource_internal_id", id),
                    new SearchService.KeyValue("catalogue_id", catalogueId),
                    new SearchService.KeyValue("published", "true"));
        }
        return get(id);
    }

    public Paging<T> getAll(FacetFilter ff) {
        return getAll(ff, null);
    }

    public Paging<T> getAll(FacetFilter ff, Authentication authentication) {
        ff.setResourceType(getResourceTypeName());
        ff.addFilter("published", true);
        Paging<T> paging = genericResourceService.getResults(ff);
        if (!paging.getResults().isEmpty() && !paging.getFacets().isEmpty()) {
            paging.setFacets(facetLabelService.generateLabels(paging.getFacets()));
        }
        return paging;
    }

    @Override
    public Paging<T> getAllResourcesOfAnOrganisation(String organisationId, FacetFilter ff) {
        ff.addFilter("resource_owner", organisationId);
        return getAll(ff);
    }

    @Override
    public Paging<HighlightedResult<T>> searchResources(FacetFilter ff) {
        ff.setResourceType(getResourceTypeName());
        ff.addFilter("published", true);
        Paging<HighlightedResult<T>> paging = genericResourceService.getHighlightedResults(ff);
        if (!paging.getResults().isEmpty() && !paging.getFacets().isEmpty()) {
            paging.setFacets(facetLabelService.generateLabels(paging.getFacets()));
        }
        return paging;
    }

    @Override
    public Paging<T> getMy(FacetFilter filter, Authentication authentication) {
        throw new NotImplementedException();
    }

    public T add(T t, Authentication auth) {
        return add(t, false);
    }

    public T add(T t, boolean registerPID) {
        String lowerLevelId = t.getId();
        t.setId(t.getIdentifiers().getPid());
        t.getMetadata().setPublished(true);

        // sets public ids to fields
        updateIdsToPublic(t);

        T ret;
        logger.info("{} '{}' is being published with id '{}'", t.getClass().getSimpleName(), lowerLevelId, t.getId());
        ret = genericResourceService.add(getResourceTypeName(), t, false);

        // Post PID only once the public resource has actually been stored
        if (pidServiceEnabled && registerPID) {
            try {
                logger.info("Posting {} with id {} to PID service", t.getClass().getSimpleName(), t.getId());
                pidIssuer.postPID(t, getResourceTypeName(), null);
            } catch (Exception e) {
                logger.error("Error during posting {}-{} to the PID Service", t.getClass().getSimpleName(), t.getId(), e);
            }
        }
        jmsService.convertAndSendTopic(getResourceTypeName() + ".create", t);
        return ret;
    }

    public T update(T t, Authentication authentication) {
        return update(t, false);
    }

    public T update(T t, boolean registerPID) {
        T published = get(t.getIdentifiers().getPid(), t.getCatalogueId());
        t.setIdentifiers(published.getIdentifiers());
        t.setId(published.getId());
        t.getMetadata().setPublished(true);

        // sets public ids to fields
        updateIdsToPublic(t);

        logger.info("Updating public {} with id '{}'", t.getClass().getSimpleName(), t.getId());
        T ret;
        ret = genericResourceService.update(getResourceTypeName(), t, false);

        // Update PID only once the public resource has actually been stored.
        // Async: the PUT must not wait on the PID service; a clone avoids racing with later mutations
        if (pidServiceEnabled && registerPID) {
            try {
                logger.info("Updating PID record of {} with id {} on PID service", t.getClass().getSimpleName(), t.getId());
                pidIssuer.postPIDAsync(ObjectUtils.clone(t), getResourceTypeName(), null);
            } catch (Exception e) {
                // e.g. the defensive clone failing; the PID step must never fail the update
                logger.error("Error during posting {}-{} to the PID Service", t.getClass().getSimpleName(), t.getId(), e);
            }
        }
        jmsService.convertAndSendTopic(getResourceTypeName() + ".update", t);
        return ret;
    }

    public void delete(T t) {
        try {
            T published = get(t.getIdentifiers().getPid(), t.getCatalogueId());
            logger.info("Deleting public {} with id '{}'", published.getClass().getSimpleName(), published.getId());
            genericResourceService.delete(getResourceTypeName(), published.getId());
            jmsService.convertAndSendTopic(getResourceTypeName() + ".delete", published);
        } catch (ResourceNotFoundException ignore) {
        }
    }

    @Override
    public T createPublicResource(T t, Authentication auth) {
        return add(t, auth);
    }
}