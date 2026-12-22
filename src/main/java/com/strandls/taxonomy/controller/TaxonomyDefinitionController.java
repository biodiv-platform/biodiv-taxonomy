package com.strandls.taxonomy.controller;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.glassfish.jersey.media.multipart.FormDataMultiPart;
import org.glassfish.jersey.media.multipart.FormDataParam;
import org.pac4j.core.profile.CommonProfile;

import com.strandls.activity.pojo.Activity;
import com.strandls.activity.pojo.CommentLoggingData;
import com.strandls.authentication_utility.filter.ValidateUser;
import com.strandls.authentication_utility.util.AuthUtil;
import com.strandls.esmodule.controllers.EsServicesApi;
import com.strandls.esmodule.pojo.MapQueryResponse;
import com.strandls.taxonomy.ApiConstants;
import com.strandls.taxonomy.dao.AcceptedSynonymDao;
import com.strandls.taxonomy.dao.CommonNameDao;
import com.strandls.taxonomy.dao.TaxonomyDefinitionDao;
import com.strandls.taxonomy.dao.TaxonomyRegistryDao;
import com.strandls.taxonomy.pojo.SynonymData;
import com.strandls.taxonomy.pojo.TaxonomicNames;
import com.strandls.taxonomy.pojo.TaxonomyDefinition;
import com.strandls.taxonomy.pojo.request.FileMetadata;
import com.strandls.taxonomy.pojo.request.TaxonomyPositionUpdate;
import com.strandls.taxonomy.pojo.request.TaxonomySave;
import com.strandls.taxonomy.pojo.request.TaxonomyStatusUpdate;
import com.strandls.taxonomy.pojo.response.BatchUpload;
import com.strandls.taxonomy.pojo.response.NameMatching;
import com.strandls.taxonomy.pojo.response.TaxonomyDefinitionShow;
import com.strandls.taxonomy.pojo.response.TaxonomyElasticNameListResponse;
import com.strandls.taxonomy.pojo.response.TaxonomyNameListResponse;
import com.strandls.taxonomy.pojo.response.TaxonomySearch;
import com.strandls.taxonomy.service.TaxonomyDefinitionSerivce;
import com.strandls.taxonomy.service.impl.TaxonomyESOperation;
import com.strandls.taxonomy.util.NameMatchingResultReader;
import com.strandls.taxonomy.util.TaxonomyBulkMappingThread;
import com.strandls.taxonomy.util.TaxonomyEventProducer;
import com.strandls.taxonomy.util.TaxonomyListMinimalData;
import com.strandls.taxonomy.util.TaxonomyNameMatchingThread;
import com.strandls.taxonomy.util.TaxonomyUtil;
import com.strandls.utility.controller.UtilityServiceApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.core.Response.Status;

@Tag(name = "Taxonomy Services", description = "APIs for taxonomy microservice")
@Path(ApiConstants.V1 + ApiConstants.TAXONOMY)
@Produces(MediaType.APPLICATION_JSON)
public class TaxonomyDefinitionController {

	private static final String NAME_MATCHING_BASE_PATH = "/app/data/biodiv";
	private static final String NAME_MATCHING_MODULE_PATH = "/taxonomy/namematching";

	@Inject
	private TaxonomyDefinitionSerivce taxonomyService;

	@Inject
	private TaxonomyDefinitionDao taxonomyDefinitionDao;

	@Inject
	private TaxonomyESOperation taxonomyESOperation;

	@Inject
	private AcceptedSynonymDao acceptedSynonymDao;

	@Inject
	private CommonNameDao commonNameDao;

	@Inject
	private TaxonomyRegistryDao taxonomyRegistryDao;

	@Inject
	private EsServicesApi esServicesApi;

	@Inject
	private TaxonomyEventProducer taxonomyEventProducer;

	@Inject
	private UtilityServiceApi utilityServiceApi;

	@GET
	@Path("/{taxonomyConceptId}")
	@Consumes(MediaType.TEXT_PLAIN)
	@Operation(summary = "Find Taxonomy by ID", responses = {
			@ApiResponse(responseCode = "200", description = "Taxonomy details", content = @Content(schema = @Schema(implementation = TaxonomyDefinition.class))),
			@ApiResponse(responseCode = "404", description = "Taxonomy not found", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response getTaxonomyConceptName(
			@Parameter(description = "Taxonomy Concept ID", required = true) @PathParam("taxonomyConceptId") String taxonomyConceptId) {
		try {
			Long id = Long.parseLong(taxonomyConceptId);
			TaxonomyDefinition taxonomy = taxonomyService.fetchById(id);
			return Response.status(Status.OK).entity(taxonomy).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).build();
		}
	}

	@GET
	@Path("/show/{taxonId}")
	@Consumes(MediaType.TEXT_PLAIN)
	@Operation(summary = "Find Taxonomy Details by ID", responses = {
			@ApiResponse(responseCode = "200", description = "Taxonomy details", content = @Content(schema = @Schema(implementation = TaxonomyDefinitionShow.class))),
			@ApiResponse(responseCode = "404", description = "Taxonomy not found", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response getTaxonomyDetails(
			@Parameter(description = "Taxon ID", required = true) @PathParam("taxonId") String taxonId) {
		try {
			Long id = Long.parseLong(taxonId);
			TaxonomyDefinitionShow taxonomyDefinitionShow = taxonomyService.getTaxonomyDetails(id);
			return Response.status(Status.OK).entity(taxonomyDefinitionShow).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).build();
		}
	}

	@GET
	@Path("/namelist")
	@Consumes(MediaType.TEXT_PLAIN)
	@Operation(summary = "Get taxonomy name list", responses = {
			@ApiResponse(responseCode = "200", description = "Taxonomy Name List", content = @Content(schema = @Schema(implementation = TaxonomyNameListResponse.class))),
			@ApiResponse(responseCode = "404", description = "Taxonomy list not found", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response getTaxonomyNameList(@Context HttpServletRequest request,
			@Parameter(description = "Taxon ID") @QueryParam("taxonId") Long taxonId,
			@Parameter(description = "Classification ID") @QueryParam("classificationId") Long classificationId,
			@Parameter(description = "Comma separated rank list") @QueryParam("rankList") String rankList,
			@Parameter(description = "Status list") @QueryParam("statusList") String statusList,
			@Parameter(description = "Position list") @QueryParam("positionList") String positionList,
			@Parameter(description = "Limit", example = "-1") @DefaultValue("-1") @QueryParam("limit") Integer limit,
			@Parameter(description = "Offset", example = "-1") @DefaultValue("-1") @QueryParam("offset") Integer offset) {
		try {
			TaxonomyNameListResponse response = taxonomyService.getTaxonomyNameList(taxonId, classificationId, rankList,
					statusList, positionList, limit, offset);
			return Response.ok().entity(response).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@POST
	@Path("upload")
	@Consumes({ MediaType.MULTIPART_FORM_DATA })
	@Operation(summary = "Upload the file for taxon definition", requestBody = @RequestBody(required = true, description = "Multi-part form data with file and associated info"), responses = {
			@ApiResponse(responseCode = "200", description = "Success/failure", content = @Content(schema = @Schema(implementation = FileMetadata.class))),
			@ApiResponse(responseCode = "400", description = "file not present", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "500", description = "ERROR", content = @Content(schema = @Schema(implementation = String.class))) })
	@ValidateUser
	public Response upload(@Context HttpServletRequest request, final FormDataMultiPart multiPart) {
		try {
			Map<String, Object> result = taxonomyService.uploadFile(request, multiPart);
			return Response.ok().entity(result).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@POST
	@Path(ApiConstants.UPLOAD + ApiConstants.SEARCH)
	@Consumes({ MediaType.MULTIPART_FORM_DATA })
	@Operation(summary = "Upload the file for taxon definition search", requestBody = @RequestBody(required = true, description = "Multi-part file for name matching"), responses = {
			@ApiResponse(responseCode = "200", description = "Success/failure as a map", content = @Content(schema = @Schema(implementation = NameMatching.class))),
			@ApiResponse(responseCode = "400", description = "file not present", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "500", description = "ERROR", content = @Content(schema = @Schema(implementation = String.class))) })
	@ValidateUser
	public Response uploadSearch(@Context HttpServletRequest request, final FormDataMultiPart multiPart) {
		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		if (profile == null || profile.getId() == null) {
			return Response.status(Response.Status.UNAUTHORIZED).entity("User not logged in").build();
		}
		Long userId = Long.parseLong(profile.getId());

		FormDataBodyPart filePart = multiPart.getField("file");
		FormDataBodyPart columnField = multiPart.getField("column");
		Integer index = (columnField != null) ? Integer.valueOf(columnField.getValue()) : -1;
		FormDataBodyPart synonymField = multiPart.getField("synonym");
		Integer synonym = (synonymField != null) ? Integer.valueOf(synonymField.getValue()) : -1;
		FormDataBodyPart cnameField = multiPart.getField("cname");
		Integer cname = (cnameField != null) ? Integer.valueOf(cnameField.getValue()) : -1;
		FormDataBodyPart rankField = multiPart.getField("hierarchy");
		String rank = (rankField != null) ? String.valueOf(rankField.getValue()) : null;
		if (filePart == null) {
			return Response.status(Response.Status.BAD_REQUEST).entity("File not present").build();
		}
		TaxonomyNameMatchingThread nameMatchingThread = new TaxonomyNameMatchingThread(filePart, index, synonym, cname,
				rank, esServicesApi, utilityServiceApi, NAME_MATCHING_BASE_PATH, NAME_MATCHING_MODULE_PATH, userId);

		Thread thread = new Thread(nameMatchingThread);
		thread.start();
		return Response.status(Status.OK).build();
	}

	@POST
	@Path("list")
	@Produces(MediaType.APPLICATION_JSON)
	@ValidateUser
	@Operation(summary = "Save the taxonomy list", requestBody = @RequestBody(required = true, content = @Content(array = @ArraySchema(schema = @Schema(implementation = TaxonomySave.class)))), responses = @ApiResponse(responseCode = "200", description = "Saved list", content = @Content(array = @ArraySchema(schema = @Schema(implementation = TaxonomyDefinition.class)))))
	public Response saveTaxonomyList(@Context HttpServletRequest request, List<TaxonomySave> taxonomyList) {
		try {
			List<TaxonomyDefinition> taxonomyDefinition = taxonomyService.saveList(request, taxonomyList);
			return Response.status(Status.OK).entity(taxonomyDefinition).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@POST
	@Produces(MediaType.APPLICATION_JSON)
	@ValidateUser
	@Operation(summary = "Save the taxonomy", requestBody = @RequestBody(required = true, content = @Content(schema = @Schema(implementation = TaxonomySave.class))), responses = @ApiResponse(responseCode = "200", description = "Saved Taxonomy", content = @Content(schema = @Schema(implementation = TaxonomyDefinition.class))))
	public Response saveTaxonomy(@Context HttpServletRequest request, TaxonomySave taxonomySave) {
		try {
			TaxonomyDefinition taxonomyDefinition = taxonomyService.save(request, taxonomySave);
			return Response.status(Status.OK).entity(taxonomyDefinition).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@GET
	@Path("/nameSearch")
	@Produces(MediaType.APPLICATION_JSON)
	@Operation(summary = "Get taxonomy based on the canonical name and rank", responses = @ApiResponse(responseCode = "200", description = "Found taxonomy", content = @Content(schema = @Schema(implementation = TaxonomySearch.class))))
	public Response getByNameSearch(
			@Parameter(description = "Scientific Name") @QueryParam("scientificName") String scientificName,
			@Parameter(description = "Rank name") @QueryParam("rankName") String rankName) {
		try {
			TaxonomySearch taxonomySearch = taxonomyService.getByNameSearch(scientificName, rankName);
			return Response.status(Status.OK).entity(taxonomySearch).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@GET
	@Path("/search")
	@Produces(MediaType.APPLICATION_JSON)
	@Transactional
	@Operation(summary = "Search taxonomy based on the name", responses = @ApiResponse(responseCode = "200", description = "Found taxonomy search result", content = @Content(schema = @Schema(implementation = Object.class))))
	public Response search(@Parameter(description = "Search term") @QueryParam("term") String term) {
		try {
			Object name = taxonomyDefinitionDao.search(term);
			return Response.status(Status.OK).entity(name).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@GET
	@Path("/retrieve/specificSearch")
	@Produces(MediaType.APPLICATION_JSON)
	@Transactional
	@Operation(summary = "Search taxonomy based on the Ids", responses = @ApiResponse(responseCode = "200", description = "Found taxonomy", content = @Content(array = @ArraySchema(schema = @Schema(implementation = String.class)))))
	public Response specificSearch(@Parameter(description = "Search term") @QueryParam("term") String term,
			@Parameter(description = "Classification ID") @QueryParam("classification") Long classificationId,
			@Parameter(description = "Taxon ID") @QueryParam("taxonid") Long taxonid) {
		try {
			List<String> resultTaxonIds = taxonomyDefinitionDao.specificSearch(term, taxonid);
			return Response.status(Status.OK).entity(resultTaxonIds).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@GET
	@Path(ApiConstants.NAMES + "/{taxonomyId}")
	@Consumes(MediaType.TEXT_PLAIN)
	@Operation(summary = "Get the common name and synonyms", responses = {
			@ApiResponse(responseCode = "200", description = "Taxonomic names based on taxonomyId", content = @Content(schema = @Schema(implementation = TaxonomicNames.class))),
			@ApiResponse(responseCode = "400", description = "unable to get the names", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response getNames(
			@Parameter(description = "Taxonomy ID", required = true) @PathParam("taxonomyId") String taxonomyId) {
		try {
			Long taxonId = Long.parseLong(taxonomyId);
			TaxonomicNames result = taxonomyService.findSynonymCommonName(taxonId);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_GATEWAY).entity(e.getMessage()).build();
		}
	}

	@PUT
	@Path("name")
	@Consumes(MediaType.TEXT_PLAIN)
	@Operation(summary = "Update the name of taxonomy", requestBody = @RequestBody(required = true, description = "The new scientific name"), responses = @ApiResponse(responseCode = "200", description = "Updated taxonomy", content = @Content(schema = @Schema(implementation = TaxonomyDefinitionShow.class))))
	@ValidateUser
	public Response updateName(@Context HttpServletRequest request,
			@Parameter(description = "Taxon ID") @QueryParam("taxonId") Long taxonId,
			@Parameter(description = "Taxon Name") @QueryParam("taxonName") String taxonName) {
		try {
			TaxonomyDefinitionShow taxonomyDefinitionShow = taxonomyService.updateName(request, taxonId, taxonName);
			return Response.status(Status.OK).entity(taxonomyDefinitionShow).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@PUT
	@Path("status")
	@Operation(summary = "Update the taxonomy status (accepted or synonym)", requestBody = @RequestBody(required = true, content = @Content(schema = @Schema(implementation = TaxonomyStatusUpdate.class))), responses = @ApiResponse(responseCode = "200", description = "Updated taxonomy status", content = @Content(schema = @Schema(implementation = TaxonomyDefinitionShow.class))))
	@ValidateUser
	public Response updateStatus(@Context HttpServletRequest request, TaxonomyStatusUpdate taxonomyStatusUpdate) {
		try {
			TaxonomyDefinitionShow taxonomyDefinitionShow = taxonomyService.updateStatus(request, taxonomyStatusUpdate);
			return Response.status(Status.OK).entity(taxonomyDefinitionShow).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@PUT
	@Path("position")
	@Operation(summary = "Update the position of taxonomy (raw or working)", requestBody = @RequestBody(required = true, content = @Content(schema = @Schema(implementation = TaxonomyPositionUpdate.class))), responses = @ApiResponse(responseCode = "200", description = "Updated taxonomy position", content = @Content(schema = @Schema(implementation = TaxonomyDefinitionShow.class))))
	@ValidateUser
	public Response updatePosition(@Context HttpServletRequest request, TaxonomyPositionUpdate taxonomyPositionUpdate) {
		try {
			TaxonomyDefinitionShow taxonomyDefinitionShow = taxonomyService.updatePosition(request,
					taxonomyPositionUpdate);
			return Response.status(Status.OK).entity(taxonomyDefinitionShow).build();
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build());
		}
	}

	@POST
	@Path(ApiConstants.UPDATE + ApiConstants.SYNONYM + "/{taxonId}")
	@Consumes(MediaType.APPLICATION_JSON)
	@ValidateUser
	@Operation(summary = "Update and add synonyms to taxonomy", requestBody = @RequestBody(required = true, content = @Content(schema = @Schema(implementation = SynonymData.class))), responses = @ApiResponse(responseCode = "200", description = "Updated synonyms", content = @Content(array = @ArraySchema(schema = @Schema(implementation = TaxonomyDefinition.class)))))
	public Response updateAddSynonym(@Context HttpServletRequest request,
			@Parameter(description = "Species ID") @QueryParam("speciesId") String speciesId,
			@Parameter(description = "Taxon ID", required = true) @PathParam("taxonId") String taxonId,
			SynonymData synonymData) {
		try {
			Long sId = speciesId != null ? Long.parseLong(speciesId) : null;
			Long tId = Long.parseLong(taxonId);
			List<TaxonomyDefinition> result = taxonomyService.updateAddSynonym(request, sId, tId, synonymData);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@DELETE
	@Path(ApiConstants.REMOVE + ApiConstants.SYNONYM + "/{taxonId}/{synonymId}")
	@ValidateUser
	@Operation(summary = "Delete synonym for a taxonomy", responses = @ApiResponse(responseCode = "200", description = "List of available synonyms", content = @Content(array = @ArraySchema(schema = @Schema(implementation = TaxonomyDefinition.class)))))
	public Response removeSynonyms(@Context HttpServletRequest request,
			@Parameter(description = "Species ID") @QueryParam("speciesId") String speciesId,
			@Parameter(description = "Taxon ID", required = true) @PathParam("taxonId") String taxonId,
			@Parameter(description = "Synonym ID", required = true) @PathParam("synonymId") String synonymId) {
		try {
			Long sId = speciesId != null ? Long.parseLong(speciesId) : null;
			Long tId = Long.parseLong(taxonId);
			Long synonId = Long.parseLong(synonymId);
			List<TaxonomyDefinition> result = taxonomyService.deleteSynonym(request, sId, tId, synonId);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@PUT
	@Path(ApiConstants.ELASTIC + ApiConstants.UPDATE)
	@Consumes(MediaType.TEXT_PLAIN)
	@ValidateUser
	@Operation(summary = "Update the elastic index for taxon", responses = @ApiResponse(responseCode = "200", description = "Elastic index updated", content = @Content(array = @ArraySchema(schema = @Schema(implementation = MapQueryResponse.class)))))
	public Response updateElastic(@Context HttpServletRequest request,
			@Parameter(description = "Comma separated Taxon IDs") @QueryParam("taxonIds") String taxonIdsString) {
		try {
			if (TaxonomyUtil.isAdmin(request)) {
				List<Long> taxonIds = Arrays.asList(taxonIdsString.split(",")).stream().map(Long::parseLong)
						.collect(Collectors.toList());
				List<MapQueryResponse> mapQueryResponses = taxonomyESOperation.pushToElastic(taxonIds);
				return Response.status(Status.OK).entity(mapQueryResponses).build();
			} else {
				throw new WebApplicationException(
						Response.status(Response.Status.UNAUTHORIZED).entity("Only admin can do the reindex").build());
			}
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.BAD_REQUEST).entity(e.getMessage()).build());
		}
	}

	@PUT
	@Path(ApiConstants.ELASTIC + ApiConstants.REINDEX)
	@Consumes(MediaType.TEXT_PLAIN)
	@ValidateUser
	@Operation(summary = "Reindex the complete elastic for all taxon Ids", responses = @ApiResponse(responseCode = "200", description = "Elastic index reindexed", content = @Content(array = @ArraySchema(schema = @Schema(implementation = MapQueryResponse.class)))))
	public Response reIndexElastic(@Context HttpServletRequest request) {
		try {
			if (TaxonomyUtil.isAdmin(request)) {
				List<MapQueryResponse> mapQueryResponses = taxonomyESOperation.reIndexElastic();
				return Response.status(Status.OK).entity(mapQueryResponses).build();
			} else {
				throw new WebApplicationException(
						Response.status(Response.Status.UNAUTHORIZED).entity("Only admin can do the reindex").build());
			}
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.BAD_REQUEST).entity(e.getMessage()).build());
		}
	}

	@POST
	@Path(ApiConstants.ADD + ApiConstants.COMMENT)
	@Consumes(MediaType.APPLICATION_JSON)
	@ValidateUser
	@Operation(summary = "Log taxonomy Comment", requestBody = @RequestBody(required = true, content = @Content(schema = @Schema(implementation = CommentLoggingData.class))), responses = @ApiResponse(responseCode = "200", description = "Logged comment", content = @Content(schema = @Schema(implementation = Activity.class))))
	public Response addComment(@Context HttpServletRequest request, CommentLoggingData loggingData) {
		try {
			Activity result = taxonomyService.logComment(request, loggingData);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@POST
	@Path(ApiConstants.TRANSFER + ApiConstants.SYNONYM + "/{taxonId}")
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)

	@ValidateUser
	@Operation(summary = "Transfer synonyms to new taxonId", responses = {
			@ApiResponse(responseCode = "200", description = "Returns source taxon details", content = @Content(schema = @Schema(implementation = TaxonomyDefinition.class))),
			@ApiResponse(responseCode = "400", description = "Unable to transfer synonyms", content = @Content(schema = @Schema(implementation = String.class))) })

	public Response transferSynonyms(@PathParam("taxonId") String taxon,
			@QueryParam("synonymIds") String synonymIdsString, @QueryParam("prevTaxonId") String prevTaxon,
			@QueryParam("selectAll") Boolean selectAll, @Context HttpServletRequest request) {
		try {
			Long taxonId = Long.parseLong(taxon);
			Long prevTaxonId = Long.parseLong(prevTaxon);
			List<Long> synonymIds = new ArrayList<>();
			if (synonymIdsString != null && !synonymIdsString.trim().isEmpty()) {
				synonymIds = Arrays.stream(synonymIdsString.split(",")).map(String::trim).filter(s -> !s.isEmpty())
						.map(Long::parseLong).collect(Collectors.toList());
			}
			TaxonomyDefinition result = taxonomyService.transferSynonyms(request, taxonId, prevTaxonId, synonymIds,
					selectAll);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@POST
	@Path(ApiConstants.TRANSFER + ApiConstants.COMMONNAME + "/{taxonId}")
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)

	@ValidateUser

	@Operation(summary = "Transfer common names", responses = {
			@ApiResponse(responseCode = "200", description = "Returns source taxon details", content = @Content(schema = @Schema(implementation = TaxonomyDefinition.class))),
			@ApiResponse(responseCode = "400", description = "Unable to transfer common names", content = @Content(schema = @Schema(implementation = String.class))) })

	public Response transferCommonNames(@PathParam("taxonId") String taxon,
			@QueryParam("commonNameIds") String commonNameIdsString, @QueryParam("prevTaxonId") String prevTaxon,
			@QueryParam("selectAll") Boolean selectAll, @Context HttpServletRequest request) {
		try {
			Long taxonId = Long.parseLong(taxon);
			Long prevTaxonId = Long.parseLong(prevTaxon);
			List<Long> commonNameIds = new ArrayList<>();
			if (commonNameIdsString != null && !commonNameIdsString.trim().isEmpty()) {
				commonNameIds = Arrays.stream(commonNameIdsString.split(",")).map(String::trim)
						.filter(s -> !s.isEmpty()).map(Long::parseLong).collect(Collectors.toList());
			}
			TaxonomyDefinition result = taxonomyService.transferCommonNames(request, taxonId, prevTaxonId,
					commonNameIds, selectAll);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@GET
	@Path("bulk")
	@Consumes(MediaType.TEXT_PLAIN)
	@Produces(MediaType.APPLICATION_JSON)
	@ValidateUser
	@Operation(summary = "Executes bulk actions", description = "Return species list data", responses = {
			@ApiResponse(responseCode = "200", description = "Species list search results", content = @Content(schema = @Schema(implementation = TaxonomyDefinition.class))),
			@ApiResponse(responseCode = "401", description = "Not logged in or invalid token", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "403", description = "Admin only", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "400", description = "Unable to search", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response listSearch(@QueryParam("bulkAction") String bulkAction, @QueryParam("selectAll") Boolean selectAll,
			@QueryParam("bulkTaxonIds") String bulkTaxonIds, @QueryParam("bulkPosition") String bulkPosition,
			@QueryParam("excludeIds") String excludeIds, @QueryParam("taxonId") Long taxonId,
			@QueryParam("rankList") String rankList, @QueryParam("statusList") String statusList,
			@QueryParam("positionList") String positionList, @Context HttpServletRequest request,
			@Context UriInfo uriInfo) {
		Response denied = rejectUnlessAdmin(request);
		if (denied != null) {
			return denied;
		}
		try {
			boolean hasAction = bulkAction != null && !bulkAction.isEmpty();
			boolean hasIds = bulkTaxonIds != null && !bulkTaxonIds.isEmpty();

			if (!hasAction || !(Boolean.TRUE.equals(selectAll) || hasIds)) {
				return Response.status(Status.OK).build();
			}

			String taxonIds = bulkTaxonIds;
			if (Boolean.TRUE.equals(selectAll)) {
				taxonIds = resolveSelectAllIds(request, taxonId, rankList, statusList, positionList, excludeIds);
				if (taxonIds.isEmpty()) {
					return Response.status(Status.OK).build();
				}
			}

			TaxonomyBulkMappingThread bulkMappingThread = new TaxonomyBulkMappingThread(false, bulkAction, taxonIds,
					bulkPosition, taxonomyDefinitionDao, acceptedSynonymDao, commonNameDao, taxonomyESOperation,
					taxonomyRegistryDao, esServicesApi, taxonomyEventProducer);

			Thread thread = new Thread(bulkMappingThread);
			thread.start();
			return Response.status(Status.OK).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	/**
	 * Null if the request comes from an admin, otherwise the response to send back.
	 */
	private static Response rejectUnlessAdmin(HttpServletRequest request) {
		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		if (profile == null || profile.getId() == null) {
			return Response.status(Status.UNAUTHORIZED).entity("User not logged in").build();
		}
		if (profile.getAttribute("roles") == null || !TaxonomyUtil.isAdmin(request)) {
			return Response.status(Status.FORBIDDEN).entity("Only admin can do this").build();
		}
		return null;
	}

	private static final int SELECT_ALL_PAGE_SIZE = 1000;

	private String resolveSelectAllIds(HttpServletRequest request, Long taxonId, String rankList, String statusList,
			String positionList, String excludeIds) throws Exception {

		Set<Long> excluded = new HashSet<>();
		if (excludeIds != null && !excludeIds.isBlank()) {
			for (String id : excludeIds.split(",")) {
				if (!id.isBlank())
					excluded.add(Long.parseLong(id.trim()));
			}
		}

		Set<Long> ids = new LinkedHashSet<>();
		Long offsetId = -1L;
		String offsetPath = "";

		while (true) {
			TaxonomyElasticNameListResponse page = taxonomyService.getEsTaxonList(request, taxonId, rankList,
					statusList, positionList, SELECT_ALL_PAGE_SIZE, offsetId, offsetPath);

			List<?> items = page == null ? null : page.getTaxonomyNameListItems();
			if (items == null || items.isEmpty())
				break;

			int before = ids.size();
			Long lastId = null;
			for (Object o : items) {
				Long id = ((TaxonomyListMinimalData) o).getId(); // adjust to your item class
				ids.add(id);
				lastId = id;
			}

			if (items.size() < SELECT_ALL_PAGE_SIZE || ids.size() == before)
				break;

			offsetId = lastId;
			offsetPath = page.getAcceptedPath();
		}

		ids.removeAll(excluded);
		return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
	}

	@GET
	@Path("esList")
	@Consumes(MediaType.TEXT_PLAIN)
	@Produces(MediaType.APPLICATION_JSON)
	@Operation(summary = "Get taxonomy name list", responses = {
			@ApiResponse(responseCode = "200", description = "Taxonomy Name List", content = @Content(schema = @Schema(implementation = TaxonomyElasticNameListResponse.class))),
			@ApiResponse(responseCode = "404", description = "Taxonomy list not found", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response getEsList(@Context HttpServletRequest request,
			@Parameter(description = "Taxon ID") @QueryParam("taxonId") Long taxonId,
			@Parameter(description = "Comma separated rank list") @QueryParam("rankList") String rankList,
			@Parameter(description = "Status list") @QueryParam("statusList") String statusList,
			@Parameter(description = "Position list") @QueryParam("positionList") String positionList,
			@Parameter(description = "Limit", example = "-1") @DefaultValue("-1") @QueryParam("limit") Integer limit,
			@Parameter(description = "Offset id", example = "-1") @DefaultValue("-1") @QueryParam("offsetId") Long offsetId,
			@Parameter(description = "Offset path") @QueryParam("offsetPath") String offsetPath,
			@Parameter(description = "Author ID, used for csv_download when the token has no user id") @QueryParam("authorId") String authorId,
			@Parameter(description = "Set to csv_download to mail the filtered list as a CSV file") @DefaultValue("list") @QueryParam("view") String view,
			@Context UriInfo uriInfo) {
		try {
			if ("csv_download".equalsIgnoreCase(view)) {
				String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
				if (authHeader == null || authHeader.isEmpty()) {
					return Response.status(Status.UNAUTHORIZED).build();
				}
				if (taxonId == null) {
					return Response.status(Status.BAD_REQUEST).entity("taxonId is required").build();
				}
				String userId = authorId;
				try {
					CommonProfile profile = AuthUtil.getProfileFromRequest(request);
					if (profile != null && profile.getId() != null)
						userId = profile.getId();
				} catch (Exception e) {
				}
				taxonomyService.csvDownload(request, taxonId, rankList, statusList, positionList,
						uriInfo.getRequestUri().toString(), userId);
				return Response.status(Status.OK).build();
			}

			TaxonomyElasticNameListResponse result = taxonomyService.getEsTaxonList(request, taxonId, rankList,
					statusList, positionList, limit, offsetId, offsetPath);
			return Response.status(Status.OK).entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	@POST
	@Path(ApiConstants.UPLOAD + ApiConstants.ASSIGN)
	@Consumes({ MediaType.MULTIPART_FORM_DATA })
	@ValidateUser
	@Operation(summary = "Upload the file for taxon definition search", requestBody = @RequestBody(required = true, description = "Multi-part file for name matching"), responses = {
			@ApiResponse(responseCode = "200", description = "Success/failure as a map", content = @Content(schema = @Schema(implementation = NameMatching.class))),
			@ApiResponse(responseCode = "400", description = "file not present", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "401", description = "Not logged in or invalid token", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "403", description = "Admin only", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "500", description = "ERROR", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response uploadAssign(@Context HttpServletRequest request, final FormDataMultiPart multiPart) {
		Response denied = rejectUnlessAdmin(request);
		if (denied != null) {
			return denied;
		}
		// Required fields
		FormDataBodyPart filePart = multiPart.getField("file");
		if (filePart == null) {
			return Response.status(Response.Status.BAD_REQUEST).entity("File not present").build();
		}
		Integer nameSourceIdCol;
		Integer viaDatasourceCol;
		Integer matchIdCol;
		Integer matchDatabaseNameCol;
		try {
			nameSourceIdCol = optionalColumn(multiPart, "nameSourceIdColumn");
			viaDatasourceCol = optionalColumn(multiPart, "viaDatasourceColumn");
			matchIdCol = optionalColumn(multiPart, "matchIdColumn");
			matchDatabaseNameCol = optionalColumn(multiPart, "matchDatabaseNameColumn");
		} catch (IllegalArgumentException e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
		try {
			List<BatchUpload> result = taxonomyService.assignUpload(request, filePart, nameSourceIdCol,
					viaDatasourceCol, matchIdCol, matchDatabaseNameCol);
			return Response.ok().entity(result).build();
		} catch (IOException e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		}
	}

	private static Integer optionalColumn(FormDataMultiPart multiPart, String field) {
		FormDataBodyPart part = multiPart.getField(field);
		if (part == null || part.getValue() == null || part.getValue().isBlank()) {
			return null;
		}
		try {
			int col = Integer.parseInt(part.getValue().trim());
			if (col < 0) {
				throw new IllegalArgumentException(field + " must not be negative");
			}
			return col;
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(field + " must be a column number");
		}
	}

	@POST
	@Path(ApiConstants.BATCHUPLOAD)
	@Consumes({ MediaType.APPLICATION_JSON })
	@Produces({ MediaType.APPLICATION_JSON })
	@ValidateUser
	@Operation(summary = "Confirm and create accepted taxa from batch upload", requestBody = @RequestBody(required = true, description = "List of accepted taxa to create"), responses = {
			@ApiResponse(responseCode = "200", description = "Success/failure as a map", content = @Content(schema = @Schema(implementation = BatchUpload.class))),
			@ApiResponse(responseCode = "400", description = "invalid request", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "401", description = "Not logged in or invalid token", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "403", description = "Admin only", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "500", description = "ERROR", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response confirmAssign(@Context HttpServletRequest request, final List<BatchUpload> confirmRequests) {
		Response denied = rejectUnlessAdmin(request);
		if (denied != null) {
			return denied;
		}
		if (confirmRequests == null || confirmRequests.isEmpty()) {
			return Response.status(Response.Status.BAD_REQUEST).entity("No accepted taxa provided").build();
		}

		try {
			String result = taxonomyService.batchUpload(request, confirmRequests);
			return Response.ok().entity(result).build();
		} catch (Exception e) {
			return Response.status(Status.INTERNAL_SERVER_ERROR).entity(e.getMessage()).build();
		}
	}

	/**
	 * Only for migration purpose
	 *
	 * @param request
	 * @return
	 */
	@PUT
	@Path(ApiConstants.NAMES + ApiConstants.ITALICISED)
	@Consumes(MediaType.TEXT_PLAIN)
	@ValidateUser
	@Operation(summary = "Update Italicised form for all the taxonomy definition", responses = @ApiResponse(responseCode = "200", description = "Map of taxonomy definitions", content = @Content(schema = @Schema(implementation = Map.class))))
	public Response updateItalicisedForm(@Context HttpServletRequest request) {
		try {
			if (TaxonomyUtil.isAdmin(request)) {
				Map<String, TaxonomyDefinition> mapResponse = taxonomyService.updateItalicisedForm();
				return Response.status(Status.OK).entity(mapResponse).build();
			} else {
				throw new WebApplicationException(Response.status(Response.Status.UNAUTHORIZED)
						.entity("Only admin can do the complete update of the name").build());
			}
		} catch (Exception e) {
			throw new WebApplicationException(
					Response.status(Response.Status.BAD_REQUEST).entity(e.getMessage()).build());
		}
	}

	@GET
	@Path("/namematching/latest/{userId}")
	@Produces(MediaType.APPLICATION_JSON)
	@ValidateUser
	@Operation(summary = "Get the latest name-matching result file for a user", responses = {
			@ApiResponse(responseCode = "200", description = "fileName, filePath (relative to the storage base path) and lastModified", content = @Content(schema = @Schema(implementation = Map.class))),
			@ApiResponse(responseCode = "403", description = "Not the same user and not an admin", content = @Content(schema = @Schema(implementation = String.class))),
			@ApiResponse(responseCode = "404", description = "No name-matching file for this user", content = @Content(schema = @Schema(implementation = String.class))) })
	public Response getLatestNameMatchingFile(@Context HttpServletRequest request, @PathParam("userId") Long userId) {
		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		if (profile == null || profile.getId() == null) {
			return Response.status(Status.UNAUTHORIZED).entity("User not logged in").build();
		}

		if (!String.valueOf(userId).equals(profile.getId()) && !TaxonomyUtil.isAdmin(request)) {
			return Response.status(Status.FORBIDDEN).entity("Not allowed to view another user's files").build();
		}

		File dir = new File(NAME_MATCHING_BASE_PATH + NAME_MATCHING_MODULE_PATH);
		String prefix = userId + "_";
		File[] files = dir
				.listFiles(f -> f.isFile() && f.getName().startsWith(prefix) && f.getName().endsWith(".xlsx"));
		if (files == null || files.length == 0) {
			return Response.status(Status.NOT_FOUND).entity("No name-matching file found for user " + userId).build();
		}

		File latest = Arrays.stream(files).max(Comparator.comparingLong(File::lastModified)).get();
		Map<String, Object> result = new HashMap<>();
		result.put("fileName", latest.getName());
		result.put("filePath", NAME_MATCHING_MODULE_PATH + "/" + latest.getName());
		result.put("lastModified", latest.lastModified());
		return Response.ok(result).build();
	}

	@POST
	@Path("/namematching/results")
	@Consumes(MediaType.MULTIPART_FORM_DATA)
	@Produces(MediaType.APPLICATION_JSON)
	public Response getNameMatchingResultsFromFile(@FormDataParam("file") FormDataBodyPart filePart) {

		if (filePart == null) {
			return Response.status(Status.BAD_REQUEST).entity("Missing form field 'file'").build();
		}

		byte[] bytes;
		try (InputStream in = filePart.getValueAs(InputStream.class)) {
			bytes = in.readAllBytes();
		} catch (Exception e) {
			return Response.status(Status.BAD_REQUEST).entity("Could not read the uploaded file").build();
		}

		if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') {
			String preview = new String(bytes, 0, Math.min(bytes.length, 60), StandardCharsets.UTF_8)
					.replaceAll("[^\\x20-\\x7E]", "?");
			String message = "The uploaded 'file' is not an .xlsx file: received " + bytes.length
					+ " bytes, content type '" + filePart.getMediaType() + "', starting with '" + preview + "'";
			return Response.status(Status.BAD_REQUEST).entity(message).build();
		}

		try {
			NameMatching result = NameMatchingResultReader.read(new ByteArrayInputStream(bytes));
			return Response.ok(result).build();
		} catch (IllegalArgumentException e) {
			return Response.status(Status.BAD_REQUEST).entity(e.getMessage()).build();
		} catch (Exception e) {
			return Response.status(Status.INTERNAL_SERVER_ERROR).entity("Could not read the file").build();
		}
	}

}
