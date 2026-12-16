/** */
package com.strandls.taxonomy.service.impl;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.strandls.activity.ApiClient;
import com.strandls.activity.controller.ActivityServiceApi;
import com.strandls.activity.pojo.MailData;
import com.strandls.activity.pojo.SpeciesActivityLogging;
import com.strandls.activity.pojo.TaxonomyActivityLogging;
import com.strandls.taxonomy.Headers;

import jakarta.inject.Inject;

/**
 * @author Abhishek Rudra
 */
public class LogActivities {

	@Inject
	private ActivityServiceApi activityService;

	@Inject
	private Headers headers;

	private final Logger logger = LoggerFactory.getLogger(LogActivities.class);

	public static final int BULK_SIZE = 1000;

	public void logSpeciesActivity(String authHeader, String activityDescription, Long rootObjectId,
			Long subRootObjectId, String rootObjectType, Long activityId, String activityType, MailData mailData) {

		try {
			SpeciesActivityLogging activityLogging = new SpeciesActivityLogging();
			activityLogging.setActivityDescription(activityDescription);
			activityLogging.setActivityId(activityId);
			activityLogging.setActivityType(activityType);
			activityLogging.setRootObjectId(rootObjectId);
			activityLogging.setRootObjectType(rootObjectType);
			activityLogging.setSubRootObjectId(subRootObjectId);
			activityLogging.setMailData(mailData);
			activityServiceFor(authHeader).logSpeciesActivities(activityLogging);

		} catch (Exception e) {
			logger.error(e.getMessage());
		}
	}

	public void logTaxonomyActivities(String authHeader, String activityDescription, Long rootObjectId,
			Long subRootObjectId, String rootObjectType, Long activityId, String activityType) {
		try {

			TaxonomyActivityLogging activityLogging = new TaxonomyActivityLogging();
			activityLogging.setActivityDescription(activityDescription);
			activityLogging.setActivityId(activityId);
			activityLogging.setActivityType(activityType);
			activityLogging.setRootObjectId(rootObjectId);
			activityLogging.setRootObjectType(rootObjectType);
			activityLogging.setSubRootObjectId(subRootObjectId);
			activityServiceFor(authHeader).logTaxonomyActivities(activityLogging);

		} catch (Exception e) {
			logger.error(e.getMessage());
		}
	}

	public static TaxonomyActivityLogging taxonomyActivity(String activityDescription, Long rootObjectId,
			Long subRootObjectId, String rootObjectType, Long activityId, String activityType) {
		TaxonomyActivityLogging activityLogging = new TaxonomyActivityLogging();
		activityLogging.setActivityDescription(activityDescription);
		activityLogging.setActivityId(activityId);
		activityLogging.setActivityType(activityType);
		activityLogging.setRootObjectId(rootObjectId);
		activityLogging.setRootObjectType(rootObjectType);
		activityLogging.setSubRootObjectId(subRootObjectId);
		return activityLogging;
	}

	public void logTaxonomyActivitiesBulk(String authHeader, List<TaxonomyActivityLogging> activities) {
		if (activities == null || activities.isEmpty()) {
			return;
		}
		ActivityServiceApi userActivityService = activityServiceFor(authHeader);
		for (int from = 0; from < activities.size(); from += BULK_SIZE) {
			List<TaxonomyActivityLogging> batch = activities.subList(from,
					Math.min(from + BULK_SIZE, activities.size()));
			try {
				Integer saved = userActivityService.logTaxonomyActivitiesBulk(batch);
				if (saved == null || saved < batch.size()) {
					logger.warn("Bulk taxonomy activity: {} of {} saved (unknown activity types are skipped)", saved,
							batch.size());
				}
			} catch (Exception e) {
				logger.error("Bulk taxonomy activity: a batch of {} failed: {}", batch.size(), e.getMessage());
			}
		}
	}

	/**
	 * The injected {@link ActivityServiceApi} is a singleton and keeps the token as
	 * a default header, so setting it there would leak one user's token into
	 * another's concurrent call. This returns an instance holding only this user's
	 * token; the underlying HTTP client is still shared.
	 */
	private ActivityServiceApi activityServiceFor(String authHeader) {
		ApiClient shared = activityService.getApiClient();
		ApiClient own = new ApiClient();
		own.setBasePath(shared.getBasePath());
		own.setHttpClient(shared.getHttpClient());
		return headers.addActivityHeader(new ActivityServiceApi(own), authHeader);
	}
}
