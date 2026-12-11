/** */
package com.strandls.taxonomy;

import com.strandls.activity.controller.ActivityServiceApi;
import com.strandls.user.controller.UserServiceApi;

import jakarta.ws.rs.core.HttpHeaders;

/**
 * @author Abhishek Rudra
 */
public class Headers {

	public ActivityServiceApi addActivityHeader(ActivityServiceApi activityService, String authHeaders) {
		activityService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeaders);
		return activityService;
	}

	public DataTableServiceApi addDataTableHeaders(DataTableServiceApi dataTableService, String authHeader) {
		dataTableService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return dataTableService;
	}

	public UserServiceApi addUserHeader(UserServiceApi userService, String authHeader) {
		userService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return userService;
	}
}
