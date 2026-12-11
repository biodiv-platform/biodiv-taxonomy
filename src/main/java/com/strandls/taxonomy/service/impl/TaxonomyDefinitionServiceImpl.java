/** */
package com.strandls.taxonomy.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.NumberToTextConverter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.glassfish.jersey.media.multipart.FormDataMultiPart;
import org.pac4j.core.profile.CommonProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opencsv.CSVReader;
import com.strandls.activity.controller.ActivityServiceApi;
import com.strandls.activity.pojo.Activity;
import com.strandls.activity.pojo.CommentLoggingData;
import com.strandls.authentication_utility.util.AuthUtil;
import com.strandls.esmodule.controllers.EsServicesApi;
import com.strandls.esmodule.pojo.AggregationResponse;
import com.strandls.esmodule.pojo.Breadcrumb;
import com.strandls.esmodule.pojo.MapAndBoolQuery;
import com.strandls.esmodule.pojo.MapAndMatchPhraseQuery;
import com.strandls.esmodule.pojo.MapAndRangeQuery;
import com.strandls.esmodule.pojo.MapDocument;
import com.strandls.esmodule.pojo.MapExistQuery;
import com.strandls.esmodule.pojo.MapOrBoolQuery;
import com.strandls.esmodule.pojo.MapOrMatchPhraseQuery;
import com.strandls.esmodule.pojo.MapOrRangeQuery;
import com.strandls.esmodule.pojo.MapResponse;
import com.strandls.esmodule.pojo.MapSearchParams;
import com.strandls.esmodule.pojo.MapSearchQuery;
import com.strandls.esmodule.pojo.TaxonMatchQuery;
import com.strandls.esmodule.pojo.TaxonomyUpdateData;
import com.strandls.esmodule.pojo.TaxonomyBulkUpdateData;
import com.strandls.esmodule.pojo.TaxonomyBulkUpdateRequest;
import com.strandls.esmodule.pojo.MapSearchParams.SortTypeEnum;
import com.strandls.taxonomy.Headers;
import com.strandls.taxonomy.dao.AcceptedSynonymDao;
import com.strandls.taxonomy.dao.CommonNameDao;
import com.strandls.taxonomy.dao.TaxonomyDefinitionDao;
import com.strandls.taxonomy.dao.TaxonomyRegistryDao;
import com.strandls.taxonomy.pojo.AcceptedSynonym;
import com.strandls.taxonomy.pojo.CommonName;
import com.strandls.taxonomy.pojo.MapAggregationResponse;
import com.strandls.taxonomy.pojo.Rank;
import com.strandls.taxonomy.pojo.SynonymData;
import com.strandls.taxonomy.pojo.TaxonomicNames;
import com.strandls.taxonomy.pojo.TaxonomyDefinition;
import com.strandls.taxonomy.pojo.TaxonomyRegistry;
import com.strandls.taxonomy.pojo.enumtype.TaxonomyPosition;
import com.strandls.taxonomy.pojo.enumtype.TaxonomyStatus;
import com.strandls.taxonomy.pojo.request.FileMetadata;
import com.strandls.taxonomy.pojo.request.TaxonomyPositionUpdate;
import com.strandls.taxonomy.pojo.request.TaxonomySave;
import com.strandls.taxonomy.pojo.request.TaxonomyStatusUpdate;
import com.strandls.taxonomy.pojo.response.BatchUpload;
import com.strandls.taxonomy.pojo.response.BreadCrumb;
import com.strandls.taxonomy.pojo.response.TaxonomyDefinitionAndRegistry;
import com.strandls.taxonomy.pojo.response.TaxonomyDefinitionShow;
import com.strandls.taxonomy.pojo.response.TaxonomyElasticNameListResponse;
import com.strandls.taxonomy.pojo.response.TaxonomyNameListResponse;
import com.strandls.taxonomy.pojo.response.TaxonomyRegistryResponse;
import com.strandls.taxonomy.pojo.response.TaxonomySearch;
import com.strandls.taxonomy.pojo.response.NameMatching;
import com.strandls.taxonomy.service.CommonNameSerivce;
import com.strandls.taxonomy.service.RankSerivce;
import com.strandls.taxonomy.service.TaxonomyDefinitionSerivce;
import com.strandls.taxonomy.service.TaxonomyPermisisonService;
import com.strandls.taxonomy.service.TaxonomyRegistryService;
import com.strandls.taxonomy.service.exception.TaxonCreationException;
import com.strandls.taxonomy.service.exception.UnRecongnizedRankException;
import com.strandls.taxonomy.util.AbstractService;
import com.strandls.taxonomy.util.TaxonomyBatchUploadThread;
import com.strandls.taxonomy.util.TaxonomyCache;
import com.strandls.taxonomy.util.TaxonomyEventProducer;
import com.strandls.taxonomy.util.TaxonomyListCSVThread;
import com.strandls.taxonomy.util.TaxonomyListMinimalData;
import com.strandls.taxonomy.util.TaxonomyUtil;
import com.strandls.user.controller.UserServiceApi;
import com.strandls.utility.ApiException;
import com.strandls.utility.controller.UtilityServiceApi;
import com.strandls.utility.pojo.Language;
import com.strandls.utility.pojo.ParsedName;

import jakarta.inject.Inject;
import jakarta.persistence.NoResultException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * @author Vilay
 */
public class TaxonomyDefinitionServiceImpl extends AbstractService<TaxonomyDefinition>
		implements TaxonomyDefinitionSerivce {

	@Inject
	private TaxonomyDefinitionDao taxonomyDao;

	@Inject
	private TaxonomyEventProducer taxonomyEventProducer;

	@Inject
	private TaxonomyESOperation taxonomyESUpdate;

	@Inject
	private TaxonomyRegistryDao taxonomyRegistryDao;

	@Inject
	private TaxonomyRegistryService taxonomyRegistryService;

	@Inject
	private UtilityServiceApi utilityServiceApi;

	@Inject
	private EsServicesApi esServicesApi;

	@Inject
	private RankSerivce rankService;

	@Inject
	private AcceptedSynonymDao acceptedSynonymDao;

	@Inject
	private CommonNameDao commonNameDao;

	@Inject
	private CommonNameSerivce commonNameSerivce;

	@Inject
	private ObjectMapper objectMapper;

	@Inject
	private TaxonomyCache taxonomyCache;

	@Inject
	private LogActivities logActivity;

	@Inject
	private TaxonomyPermisisonService permissionService;

	@Inject
	private ActivityServiceApi activityService;

	@Inject
	private Headers headers;

	@Inject
	private UserServiceApi userService;

	private final Logger logger = LoggerFactory.getLogger(TaxonomyDefinitionServiceImpl.class);

	static final Long UPLOADER_ID = 1L;

	private final String simpleFormatForDate = "yyyy-MM-dd'T'HH:mm:ss";

	private final ExecutorService executor = Executors.newFixedThreadPool(3);

	@Inject
	public TaxonomyDefinitionServiceImpl(TaxonomyDefinitionDao dao) {
		super(dao);
	}

	@Override
	public TaxonomyDefinition fetchById(Long id) {
		return taxonomyDao.findById(id);
	}

	@Override
	public TaxonomyDefinitionShow getTaxonomyDetails(Long id) {
		TaxonomyDefinitionShow taxonomyDefinitionShow = new TaxonomyDefinitionShow();

		TaxonomyDefinition taxonomyDefinition = fetchById(id);
		taxonomyDefinitionShow.setTaxonomyDefinition(taxonomyDefinition);

		List<BreadCrumb> hierarchy = taxonomyRegistryService.fetchByTaxonomyId(id);
		taxonomyDefinitionShow.setHierarchy(hierarchy);

		if (TaxonomyStatus.ACCEPTED.name().equals(taxonomyDefinition.getStatus())) {
			List<AcceptedSynonym> accecptedSynonyms = acceptedSynonymDao.findByAccepetdId(id);

			List<TaxonomyDefinition> synonyms = new ArrayList<>();
			for (AcceptedSynonym acceptedSynonym : accecptedSynonyms) {
				TaxonomyDefinition synonym = taxonomyDao.findById(acceptedSynonym.getSynonymId());
				synonyms.add(synonym);
			}

			taxonomyDefinitionShow.setSynonymNames(synonyms);
		} else {
			List<AcceptedSynonym> accecptedSynonyms = acceptedSynonymDao.findBySynonymId(id);

			List<TaxonomyDefinition> acceptedNames = new ArrayList<>();
			for (AcceptedSynonym acceptedSynonym : accecptedSynonyms) {
				TaxonomyDefinition acceptedName = taxonomyDao.findById(acceptedSynonym.getAcceptedId());
				acceptedNames.add(acceptedName);
			}

			taxonomyDefinitionShow.setAcceptedNames(acceptedNames);
		}

		List<CommonName> commonNames = commonNameSerivce.fetchCommonNameWithLangByTaxonId(id);

		taxonomyDefinitionShow.setCommonNames(commonNames);

		return taxonomyDefinitionShow;
	}

	@Override
	public List<TaxonomyDefinition> saveList(HttpServletRequest request, List<TaxonomySave> taxonomyList)
			throws ApiException {
		List<TaxonomyDefinition> taxonomyDefinitions = new ArrayList<>();
		for (TaxonomySave taxonomySave : taxonomyList) {
			TaxonomyDefinition taxonomyDefinition = save(request, taxonomySave);
			taxonomyDefinitions.add(taxonomyDefinition);
		}
		return taxonomyDefinitions;
	}

	@Override
	public TaxonomyDefinition save(HttpServletRequest request, TaxonomySave taxonomySave) throws ApiException {

		List<TaxonomyDefinition> taxonomyDefinitions = addTaxonomyDefintionNodes(request, taxonomySave);

		TaxonomyDefinition taxonomyDefinition = null;
		if (taxonomyDefinitions.isEmpty())
			return taxonomyDefinition;

		List<Long> taxonIds = new ArrayList<>();
		for (TaxonomyDefinition td : taxonomyDefinitions) {
			taxonIds.add(td.getId());

			if (td.getRank().equalsIgnoreCase(taxonomySave.getRank())
					&& td.getStatus().equalsIgnoreCase(taxonomySave.getStatus().name()))
				taxonomyDefinition = td;
		}

		taxonomyESUpdate.pushToElastic(taxonIds);

		return taxonomyDefinition;
	}

	private List<TaxonomyDefinition> addTaxonomyDefintionNodes(HttpServletRequest request, TaxonomySave taxonomySave)
			throws ApiException {
		List<TaxonomyDefinition> createdTaxonomy;
		try {
			createdTaxonomy = addTaxonomy(request, taxonomySave);
		} catch (TaxonCreationException | UnRecongnizedRankException e) {
			return new ArrayList<>();
		}

		if (createdTaxonomy.isEmpty())
			return new ArrayList<>();

		return createdTaxonomy;
	}

	public TaxonomyDefinition createNotAssignedName(String rank, TaxonomyPosition position, Long userId)
			throws UnRecongnizedRankException, ApiException, TaxonCreationException {
		ParsedName parsedName = taxonomyCache.getName(rank, "Not assigned");
		return taxonomyDao.createTaxonomyDefiniiton(parsedName, rank, TaxonomyStatus.ACCEPTED, position, "", "",
				userId);
	}

	private TaxonomyDefinition createRoot(StringBuilder path) throws ApiException, TaxonCreationException {
		ParsedName parsedName = utilityServiceApi.getNameParsed("Root");
		TaxonomyDefinition taxonomyDefinition = taxonomyDao.createTaxonomyDefiniiton(parsedName, "root",
				TaxonomyStatus.ACCEPTED, TaxonomyPosition.CLEAN, null, null, null);
		Long taxonomyDefinitionId = taxonomyDefinition.getId();

		path.append(taxonomyDefinitionId);
		taxonomyRegistryDao.createRegistry(null, path.toString(), "root", taxonomyDefinitionId, null, null);

		return taxonomyDefinition;
	}

	private TaxonomyDefinition updateTaxonomyDefinition(Long taxonId, ParsedName parsedName, String rankName,
			TaxonomyStatus taxonomyStatus, TaxonomyPosition taxonomyPosition, String source, String sourceId,
			Long uploaderId) {

		TaxonomyDefinition taxonomyDefinition = taxonomyDao.findById(taxonId);

		String canonicalName = parsedName.getCanonical().getFull();
		String binomialName = TaxonomyUtil.getBinomialName(canonicalName);
		String italicisedForm = TaxonomyUtil.getItalicisedForm(parsedName, rankName);
		String status = taxonomyStatus.name();
		String position = taxonomyPosition.name();

		taxonomyDefinition.setBinomialForm(binomialName);
		taxonomyDefinition.setCanonicalForm(canonicalName);
		taxonomyDefinition.setItalicisedForm(italicisedForm);
		taxonomyDefinition.setName(parsedName.getVerbatim().trim());
		taxonomyDefinition.setNormalizedForm(parsedName.getNormalized());
		taxonomyDefinition.setRank(rankName);
		taxonomyDefinition.setStatus(status);
		taxonomyDefinition.setPosition(position);
		taxonomyDefinition.setUploaderId(uploaderId);
		taxonomyDefinition.setViaDatasource(source);
		taxonomyDefinition.setNameSourceId(sourceId);
		taxonomyDefinition
				.setAuthorYear(parsedName.getAuthorship() != null ? parsedName.getAuthorship().getVerbatim() : null);

		taxonomyDefinition = taxonomyDao.update(taxonomyDefinition);
		return taxonomyDefinition;
	}

	private List<TaxonomyDefinition> addTaxonomy(HttpServletRequest request, TaxonomySave taxonomyData)
			throws ApiException, TaxonCreationException, UnRecongnizedRankException {

		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		Long userId = Long.parseLong(profile.getId());

		// Check for the valid hierarchy if the status is accepted.
		TaxonomyStatus status = taxonomyData.getStatus();
		TaxonomyPosition position = taxonomyData.getPosition();
		List<Rank> ranks = taxonomyCache.getRanks();

		String source = taxonomyData.getSource();
		String sourceId = taxonomyData.getSourceId();

		String rankName = taxonomyData.getRank().toLowerCase();
		String scientificName = taxonomyData.getScientificName();

		StringBuilder path = new StringBuilder();

		ParsedName parsedName = taxonomyCache.getName(rankName, scientificName);
		TaxonomyDefinition taxonomyDefinition = getLeafMatchedNode(parsedName, rankName, status);

		List<TaxonomyDefinition> taxonomyDefinitions = new ArrayList<>();

		// Create the node if doesn't exist
		if (taxonomyDefinition == null) {

			// Create and update hierarchy if not exist
			if (status.equals(TaxonomyStatus.ACCEPTED)) {
				Map<String, TaxonomyDefinition> hierarchyCreated = updateAndCreateHierarchyUtil(request, path, ranks,
						userId, taxonomyData);
				taxonomyDefinitions.addAll(hierarchyCreated.values());
			}

			// Name can be synonym as well, so kept the hierarchy creation and registry
			// creation separate
			taxonomyDefinition = taxonomyDao.createTaxonomyDefiniiton(parsedName, rankName, status, position, source,
					sourceId, userId);
			taxonomyDefinitions.add(taxonomyDefinition);

			// taxonomy Creation activity
			String desc = "Taxon created : " + taxonomyDefinition.getName();
			logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
					taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy", taxonomyDefinition.getId(),
					"Taxon created");

			// If the status is accepted add node to registry
			if (status.equals(TaxonomyStatus.ACCEPTED)) {
				Long taxonId = taxonomyDefinition.getId();
				path.append(".");
				path.append(taxonId);
				taxonomyRegistryDao.createRegistry(null, path.toString(), rankName, taxonId, userId, null);

				Map<String, ParsedName> rankToParsedName = new HashMap<>();

				Map<String, String> rankToName = taxonomyData.getRankToName();
				for (Map.Entry<String, String> e : rankToName.entrySet()) {
					ParsedName parsedRankName = taxonomyCache.getName(e.getKey(), e.getValue());
					rankToParsedName.put(e.getKey().toLowerCase(), parsedRankName);
				}

				List<TaxonomyRegistryResponse> hierarchy = taxonomyRegistryDao.getPathToRoot(taxonId, null);
				StringBuilder rPath = new StringBuilder();
				Map<String, ParsedName> contributedHierarchy = new HashMap<>();
				for (TaxonomyRegistryResponse r : hierarchy) {
					String rank = r.getRank();
					String name = r.getCanonicalForm();

					ParsedName inputParsedName = rankToParsedName.get(rank);
					if (inputParsedName != null) {
						contributedHierarchy.put(rank, inputParsedName);
					}

					if (inputParsedName != null && !inputParsedName.getCanonical().getFull().equalsIgnoreCase(name)) {

						TaxonomyDefinition checkTaxonomyDefinition = getHierarchyMatchedNode(inputParsedName, rank,
								contributedHierarchy);

						if (checkTaxonomyDefinition == null) {

							taxonomyDefinition = taxonomyDao.createTaxonomyDefiniiton(inputParsedName, rank, status,
									position, source, sourceId, userId);
							taxonomyDefinitions.add(taxonomyDefinition);

//						taxonomy Creation activity
							desc = "Taxon created : " + taxonomyDefinition.getName();
							logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
									taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy",
									taxonomyDefinition.getId(), "Taxon created");

							rPath.append(".");
							rPath.append(taxonomyDefinition.getId());
							if (rPath.length() > 0 && rPath.charAt(0) == '.') {
								rPath.deleteCharAt(0);
							}

							taxonomyRegistryDao.createRegistry(null, rPath.toString(), rank, taxonomyDefinition.getId(),
									userId, null);
						}
					} else {
						rPath.append(".");
						rPath.append(r.getId());
					}
				}
			}
		}

		// If it is synonym add it to the accepted synonym table
		if (status.equals(TaxonomyStatus.SYNONYM)) {
			Long synonymId = taxonomyDefinition.getId();
			Long acceptedId = taxonomyData.getAcceptedId();
			if (acceptedId == null)
				throw new TaxonCreationException("Accepted Id is required for the synonym");
			acceptedSynonymDao.createAcceptedSynonym(acceptedId, synonymId);
		}

		// Add Synonyms
		String synonymString = taxonomyData.getSynonyms();
		if (synonymString != null && !"".equals(synonymString.trim())) {

			Long acceptedId = taxonomyDefinition.getId();

			SynonymData synonymData = new SynonymData();
			synonymData.setName(synonymString.trim());
			synonymData.setRank(rankName);
			synonymData.setDataSource(source);
			synonymData.setDataSourceId(sourceId);

			List<TaxonomyDefinition> synonyms = addSynonym(request, acceptedId, synonymData);
			taxonomyDefinitions.addAll(synonyms);
		}

		// Add all common name
		if (taxonomyData.getCommonNames() != null) {
			Long taxonId = taxonomyDefinition.getId();
			Map<Long, String[]> languageIdToCommonNames = taxonomyData.getCommonNames();
			if (languageIdToCommonNames != null && !languageIdToCommonNames.isEmpty()) {
				commonNameSerivce.addCommonNames(taxonId, languageIdToCommonNames, source);
			}
		}

		return taxonomyDefinitions;
	}

	/**
	 * This is internally used by the addTaxonomyMethod
	 *
	 * @param request
	 * @param taxonId
	 * @param synonymData
	 * @return
	 * @throws ApiException
	 * @throws UnRecongnizedRankException
	 */
	private List<TaxonomyDefinition> addSynonym(HttpServletRequest request, Long taxonId, SynonymData synonymData)
			throws ApiException, UnRecongnizedRankException {
		List<TaxonomyDefinition> taxonomyDefinitions = new ArrayList<>();

		String name = synonymData.getName();
		String source = synonymData.getDataSource();
		String sourceId = synonymData.getDataSourceId();
		String rankName = synonymData.getRank();

		for (String synonymName : name.split(";")) {
			synonymName = synonymName.trim();

			ParsedName synonymParsedName;
			String synonymRank;

			// If any of these exception occurs then we are skipping the synonym.
			try {
				synonymParsedName = taxonomyCache.getName(rankName, synonymName);
				synonymRank = TaxonomyUtil.getRankForSynonym(synonymParsedName, rankName);
			} catch (UnRecongnizedRankException e) {
				continue;
			}

			TaxonomySave taxonomyData = new TaxonomySave();
			taxonomyData.setPosition(TaxonomyPosition.RAW);
			taxonomyData.setRank(synonymRank);
			taxonomyData.setScientificName(synonymName);
			taxonomyData.setSource(source);
			taxonomyData.setSourceId(sourceId);
			taxonomyData.setStatus(TaxonomyStatus.SYNONYM);
			taxonomyData.setAcceptedId(taxonId);

			List<TaxonomyDefinition> synonyms;
			try {
				synonyms = addTaxonomy(request, taxonomyData);
			} catch (TaxonCreationException e) {
				continue;
			}

			taxonomyDefinitions.addAll(synonyms);
		}
		return taxonomyDefinitions;
	}

	/**
	 * Utility to update and create the hierarchy
	 *
	 * @param path         - String builder which store the path for hierarchy.
	 *                     (call by reference variable)
	 * @param ranks        - Pull of object for the available rank in the system.
	 * @param userId       - userId
	 * @param taxonomyData - taxonomy Data to push in the DB
	 * @return
	 * @throws ApiException               - If there is any micro-service down.
	 * @throws TaxonCreationException     - There is problem with hierarchy
	 *                                    creation.
	 * @throws UnRecongnizedRankException
	 */
	private Map<String, TaxonomyDefinition> updateAndCreateHierarchyUtil(HttpServletRequest request, StringBuilder path,
			List<Rank> ranks, Long userId, TaxonomySave taxonomyData)
			throws ApiException, TaxonCreationException, UnRecongnizedRankException {

		Map<String, String> rankToName = taxonomyData.getRankToName();
		String source = taxonomyData.getSource();
		String sourceId = taxonomyData.getSourceId();
		TaxonomyPosition position = taxonomyData.getPosition();

		rankToName.put("root", "Root");

		// Validate the rank with the leaf node as well.
		String rankName = taxonomyData.getRank().toLowerCase();
		rankToName.put(rankName, taxonomyData.getScientificName());

		if (!TaxonomyUtil.validateHierarchy(ranks, rankToName.keySet()))
			throw new TaxonCreationException("Invalid hierarchy");

		// Remove the leaf node For hierarchy update or creation.
		rankToName.remove(rankName);

		// Generate the rank to parse name pool of object.
		Map<String, ParsedName> rankToParsedName = new HashMap<>();
		for (Map.Entry<String, String> e : rankToName.entrySet()) {
			ParsedName parsedName = taxonomyCache.getName(e.getKey(), e.getValue());
			rankToParsedName.put(e.getKey().toLowerCase(), parsedName);
		}

		return updateAndCreateHierarchy(request, path, ranks, rankToParsedName, position, source, sourceId, userId);
	}

	private Map<String, TaxonomyDefinition> updateAndCreateHierarchy(HttpServletRequest request, StringBuilder path,
			List<Rank> ranks, Map<String, ParsedName> rankToParsedName, TaxonomyPosition position, String source,
			String sourceId, Long userId) throws ApiException, TaxonCreationException {

		String highestRankName = TaxonomyUtil.getHighestInputRankName(ranks, rankToParsedName.keySet());
		ParsedName parsedName = rankToParsedName.get(highestRankName);

		TaxonomyDefinition taxonomyDefinition = getHierarchyMatchedNode(parsedName, highestRankName, rankToParsedName);

		Map<String, TaxonomyDefinition> createdHierarchy;
		// Found the match for the taxonomy
		if (taxonomyDefinition != null) {
			String taxonPath = taxonomyRegistryDao.findbyTaxonomyId(taxonomyDefinition.getId(), null).getPath();
			path.append(taxonPath);
			return new LinkedHashMap<>();
		} else {
			// Not found the match then go up the hierarchy to find the match
			rankToParsedName.remove(highestRankName);
			if (highestRankName.equalsIgnoreCase("root")) {
				TaxonomyDefinition root = createRoot(path);
				createdHierarchy = new LinkedHashMap<>();
				createdHierarchy.put("root", root);
				return createdHierarchy;
			}

			createdHierarchy = updateAndCreateHierarchy(request, path, ranks, rankToParsedName, position, source,
					sourceId, userId);

			// Generate node here and go for the higher hierarchy
			taxonomyDefinition = taxonomyDao.createTaxonomyDefiniiton(parsedName, highestRankName,
					TaxonomyStatus.ACCEPTED, position, source, sourceId, userId);
			createdHierarchy.put(highestRankName, taxonomyDefinition);

			String desc = "Taxon created : " + taxonomyDefinition.getName();
			logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
					taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy", taxonomyDefinition.getId(),
					"Taxon created");

			// Add the created taxonomy to the registry.
			Long taxonId = taxonomyDefinition.getId();
			path.append(".");
			path.append(taxonId);
			taxonomyRegistryDao.createRegistry(null, path.toString(), highestRankName, taxonId, userId, null);
		}

		return createdHierarchy;
	}

	private TaxonomyDefinition getHierarchyMatchedNode(ParsedName parsedName, String rankName,
			Map<String, ParsedName> rankToParsedName) {

		List<TaxonomyDefinition> taxonomyDefinitions = taxonomyDao
				.findByCanonicalForm(parsedName.getCanonical().getFull(), rankName);

		int maxScore = 0;
		TaxonomyDefinition matchedTaxonomy = null;
		for (TaxonomyDefinition taxonomyDefinition : taxonomyDefinitions) {

			List<TaxonomyRegistryResponse> hierarchy = taxonomyRegistryDao.getPathToRoot(taxonomyDefinition.getId(),
					null);
			int score = 0;

			for (TaxonomyRegistryResponse r : hierarchy) {
				String rank = r.getRank();
				String name = r.getCanonicalForm();
				ParsedName inputParsedName = rankToParsedName.get(rank);
				if (inputParsedName != null && inputParsedName.getCanonical().getFull().equalsIgnoreCase(name))
					score++;
			}

			if (maxScore < score) {
				maxScore = score;
				matchedTaxonomy = taxonomyDefinition;
			}
		}
		return matchedTaxonomy;
	}

	private TaxonomyDefinition getLeafMatchedNode(ParsedName parsedName, String rankName, TaxonomyStatus status) {

		if (parsedName == null || parsedName.getCanonical() == null)
			return null;

		String canonicalName = parsedName.getCanonical().getFull();

		List<TaxonomyDefinition> taxonomyDefinitions = taxonomyDao.findByCanonicalForm(canonicalName, rankName);

		String verbatim = parsedName.getVerbatim().trim();
		for (TaxonomyDefinition taxonomyDefinition : taxonomyDefinitions) {
			if (!status.name().equalsIgnoreCase(taxonomyDefinition.getStatus()))
				continue;
			if (taxonomyDefinition.getName().equals(verbatim))
				return taxonomyDefinition;
		}
		return null;
	}

	@Override
	public Map<String, Object> uploadFile(HttpServletRequest request, FormDataMultiPart multiPart)
			throws IOException, ApiException, ExecutionException {
		Map<String, Object> result = new HashMap<>();
		Long startTime = System.currentTimeMillis();
		FormDataBodyPart formdata = multiPart.getField("metadata");
		if (formdata == null) {
			throw new WebApplicationException(
					Response.status(Response.Status.BAD_REQUEST).entity("Metadata file not present").build());
		}
		InputStream metaDataInputStream = formdata.getValueAs(InputStream.class);
		InputStreamReader inputStreamReader = new InputStreamReader(metaDataInputStream, StandardCharsets.UTF_8);
		FileMetadata fileMetaData = objectMapper.readValue(inputStreamReader, FileMetadata.class);

		if ("csv".equalsIgnoreCase(fileMetaData.getFileType())) {
			formdata = multiPart.getField("csv");
			InputStream csvDataInputStream = formdata.getValueAs(InputStream.class);
			inputStreamReader = new InputStreamReader(csvDataInputStream, StandardCharsets.UTF_8);
			CSVReader reader = new CSVReader(inputStreamReader);
			Iterator<String[]> it = reader.iterator();
			String[] headers = it.next();
			fileMetaData.updateIndices(headers);

			List<Long> taxonIds = new ArrayList<>();
			while (it.hasNext()) {
				String[] data = it.next();
				TaxonomySave taxonomySave = fileMetaData.readOneRow(utilityServiceApi, data);
				if (taxonomySave != null) {

					List<TaxonomyDefinition> createdTaxonomy = addTaxonomyDefintionNodes(request, taxonomySave);

					// Push taxonomy to the elastic
					if (!createdTaxonomy.isEmpty()) {
						for (TaxonomyDefinition td : createdTaxonomy) {
							if (td != null)
								taxonIds.add(td.getId());
						}
					}
				}
			}
			if (!taxonIds.isEmpty()) {
				taxonomyESUpdate.pushToElastic(taxonIds);
			}
			reader.close();
		}
		Long endTime = System.currentTimeMillis();
		result.put("status", "success");
		result.put("uploadTime (in ms) : ", (endTime - startTime));
		result.put("Cache hit : ", TaxonomyCache.getCacheHit());
		result.put("Cache miss : ", TaxonomyCache.getCacheMiss());
		return result;
	}

	/** Max names sent to the bulk name-parser endpoint per request. */
	private static final int NAME_PARSE_BATCH_SIZE = 1000;

	/**
	 * Parses all given names via the bulk endpoint, in batches. Names that could
	 * not be parsed (or whose batch failed) are simply absent from the map.
	 */
	private Map<String, ParsedName> bulkParseNames(Collection<String> names) {
		Map<String, ParsedName> parsedNames = new HashMap<>();
		List<String> nameList = new ArrayList<>(names);

		for (int start = 0; start < nameList.size(); start += NAME_PARSE_BATCH_SIZE) {
			List<String> chunk = new ArrayList<>(
					nameList.subList(start, Math.min(start + NAME_PARSE_BATCH_SIZE, nameList.size())));
			try {
				List<ParsedName> parsed = utilityServiceApi.getBulkNameParsed(chunk);
				if (parsed == null) {
					logger.warn("Bulk name parser returned null for batch starting at {}", start);
					continue;
				}
				if (parsed.size() != chunk.size()) {
					logger.warn("Bulk name parser returned {} results for {} names", parsed.size(), chunk.size());
				}
				for (int i = 0; i < Math.min(parsed.size(), chunk.size()); i++) {
					if (parsed.get(i) != null) {
						parsedNames.put(chunk.get(i), parsed.get(i));
					}
				}
			} catch (Exception e) {
				logger.error("Bulk name parsing failed for batch starting at {}: {}", start, e.getMessage());
			}
		}
		return parsedNames;
	}

	/** Max match queries sent to the bulk match endpoint per request. */
	private static final int NAME_MATCH_BATCH_SIZE = 1000;

	/** Key for a (scientificText, canonicalText) pair in the match-result map. */
	private static String matchKey(String scientificText, String canonicalText) {
		return scientificText + "\u0000" + canonicalText;
	}

	/** Simple canonical form from the bulk-parse map, or null if unparsed. */
	private static String canonicalOf(Map<String, ParsedName> parsedNames, String name) {
		ParsedName p = parsedNames.get(name);
		if (p == null || p.getCanonical() == null) {
			return null;
		}
		String simple = p.getCanonical().getSimple();
		return (simple == null || simple.isBlank()) ? null : simple;
	}

	/**
	 * Adds a (scientificText, canonicalText) pair to the bulk match request, once.
	 */
	private static void addMatchQuery(Map<String, TaxonMatchQuery> queries, String scientificText,
			String canonicalText) {
		if (canonicalText == null) {
			return;
		}
		queries.computeIfAbsent(matchKey(scientificText, canonicalText), k -> {
			TaxonMatchQuery q = new TaxonMatchQuery();
			q.setScientificText(scientificText);
			q.setCanonicalText(canonicalText);
			return q;
		});
	}

	/**
	 * Runs all match queries via the bulk match endpoint, in batches. Returns
	 * matchKey -> list of matches (same shape as esServicesApi.match). Queries with
	 * no matches, or whose batch failed, are absent from the map.
	 */
	private Map<String, List<Object>> bulkMatchNames(Map<String, TaxonMatchQuery> queries) {
		Map<String, List<Object>> matchResults = new HashMap<>();
		List<TaxonMatchQuery> queryList = new ArrayList<>(queries.values());

		for (int start = 0; start < queryList.size(); start += NAME_MATCH_BATCH_SIZE) {
			List<TaxonMatchQuery> chunk = new ArrayList<>(
					queryList.subList(start, Math.min(start + NAME_MATCH_BATCH_SIZE, queryList.size())));
			try {
				// Endpoint is declared as Object in Swagger; actual body is a list of lists
				Object raw = esServicesApi.bulkMatch(chunk);
				if (!(raw instanceof List)) {
					logger.warn("Bulk match returned unexpected type for batch starting at {}", start);
					continue;
				}
				List<List<Object>> matched = (List<List<Object>>) raw;
				if (matched.size() != chunk.size()) {
					logger.warn("Bulk match returned {} results for {} queries", matched.size(), chunk.size());
				}
				for (int i = 0; i < Math.min(matched.size(), chunk.size()); i++) {
					List<Object> m = matched.get(i);
					if (m != null && !m.isEmpty()) {
						TaxonMatchQuery q = chunk.get(i);
						matchResults.put(matchKey(q.getScientificText(), q.getCanonicalText()), m);
					}
				}
			} catch (Exception e) {
				logger.error("Bulk match failed for batch starting at {}: {}", start, e.getMessage());
			}
		}
		return matchResults;
	}

	/** Matches for a pair from the bulk results; empty list if none. */
	private static List<Object> lookupMatches(Map<String, List<Object>> matchResults, String scientificText,
			String canonicalText) {
		List<Object> m = matchResults.get(matchKey(scientificText, canonicalText));
		return m != null ? m : new ArrayList<>();
	}

	/**
	 * taxonConceptId -> speciesId for the given taxon ids, via the bulk species-id
	 * endpoint. Taxa with no species (or a failed call) are absent from the map.
	 */
	private Map<Long, Long> fetchSpeciesIds(List<Long> taxonConceptIds) {
		Map<Long, Long> speciesIds = new HashMap<>();
		if (taxonConceptIds.isEmpty()) {
			return speciesIds;
		}
		try {
			// Endpoint is declared as Object in Swagger; JSON keys arrive as strings
			Object raw = esServicesApi.getBulkSpeciesIds(taxonConceptIds);
			if (raw instanceof Map) {
				for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
					if (e.getKey() != null && e.getValue() instanceof Number) {
						speciesIds.put(Long.valueOf(e.getKey().toString()), ((Number) e.getValue()).longValue());
					}
				}
			} else {
				logger.warn("Bulk species id lookup returned unexpected type");
			}
		} catch (Exception e) {
			logger.error("Bulk species id lookup failed for {} taxa: {}", taxonConceptIds.size(), e.getMessage());
		}
		return speciesIds;
	}

	@Override
	public NameMatching nameMatching(FormDataBodyPart filePart, Integer index, Integer synonym, Integer cname,
			String rank) throws IOException {
		InputStream inputStream = filePart.getValueAs(InputStream.class);
		Workbook workbook = new XSSFWorkbook(inputStream);
		NameMatching result = new NameMatching();
		List<Map<String, Object>> values = new ArrayList<>();
		Map<String, Object> synonymMap = new LinkedHashMap<>();
		Map<String, Object> commonNameMap = new LinkedHashMap<>();
		Map<String, Object> hierMap = new LinkedHashMap<>();
		Sheet sheet = workbook.getSheetAt(0);

		Map<Integer, String> rankMap = new HashMap<>();
		if (rank != null && !rank.isBlank()) {
			for (String ranki : rank.split("\\|")) {
				String[] rankDet = ranki.split("\\s*:\\s*");
				rankMap.put(Integer.valueOf(rankDet[1]), rankDet[0]);
			}
		}

		Map<String, Object> matchMap = new HashMap<>();

		Row headersRow = sheet.getRow(0);
		List<String> headers = new ArrayList<>();
		for (Cell header : headersRow) {
			headers.add(header.getStringCellValue());
		}

		result.setHeaders(headers);

		// ---- Pass 1: collect every name that needs parsing, then parse in bulk ----
		Set<String> namesToParse = new LinkedHashSet<>();
		for (Row row : sheet) {
			if (row.getRowNum() == 0) {
				continue;
			}
			Cell cell = row.getCell(index);
			if (cell == null) {
				continue;
			}
			namesToParse.add(cell.toString());

			if (synonym != -1) {
				Cell synonymcell = row.getCell(synonym);
				if (synonymcell != null) {
					for (String syn : synonymcell.toString().split("\\s*\\|\\s*")) {
						namesToParse.add(syn);
					}
				}
			}

			for (Integer hierIndex : rankMap.keySet()) {
				Cell hiercell = row.getCell(hierIndex);
				if (hiercell != null) {
					namesToParse.add(hiercell.toString());
				}
			}
		}
		namesToParse.removeIf(n -> n == null || n.isBlank());
		Map<String, ParsedName> parsedNames = bulkParseNames(namesToParse);

		// ---- Pass 2: collect every (cell, canonical) pair that needs matching, then
		// match in bulk ----
		// Mirrors the four esServicesApi.match(...) call sites in pass 3.
		Map<String, TaxonMatchQuery> matchQueries = new LinkedHashMap<>();
		// Rank columns: pass 3 caches by canonical name only (matchMap), using the
		// cell of the first row where that canonical appears. Track that cell.
		Map<String, String> hierFirstCell = new HashMap<>();
		for (Row row : sheet) {
			if (row.getRowNum() == 0) {
				continue;
			}
			Cell cell = row.getCell(index);
			if (cell == null) {
				continue;
			}
			String cellText = cell.toString();

			// Synonyms
			if (synonym != -1) {
				Cell synonymcell = row.getCell(synonym);
				if (synonymcell != null) {
					for (String syn : synonymcell.toString().split("\\s*\\|\\s*")) {
						addMatchQuery(matchQueries, cellText, canonicalOf(parsedNames, syn));
					}
				}
			}

			// Main name
			addMatchQuery(matchQueries, cellText, canonicalOf(parsedNames, cellText));

			// Rank columns (first occurrence of each canonical only)
			for (Integer hierIndex : rankMap.keySet()) {
				Cell hiercell = row.getCell(hierIndex);
				if (hiercell != null) {
					String hierCanonical = canonicalOf(parsedNames, hiercell.toString());
					if (hierCanonical != null && !hierFirstCell.containsKey(hierCanonical)) {
						hierFirstCell.put(hierCanonical, cellText);
						addMatchQuery(matchQueries, cellText, hierCanonical);
					}
				}
			}
		}
		Map<String, List<Object>> matchResults = bulkMatchNames(matchQueries);

		// ---- Species ids for every matched taxon (one bulk call) ----
		Set<Long> matchedTaxonIds = new LinkedHashSet<>();
		for (List<Object> matchList : matchResults.values()) {
			for (Object match : matchList) {
				Object idObj = ((Map<?, ?>) match).get("id");
				if (idObj instanceof Number) {
					matchedTaxonIds.add(((Number) idObj).longValue());
				}
			}
		}
		Map<Long, Long> speciesIds = fetchSpeciesIds(new ArrayList<>(matchedTaxonIds));

		// ---- Pass 3: build the response (unchanged, except parse + match results come
		// from the bulk maps) ----
		for (Row row : sheet) {
			if (row.getRowNum() == 0) {
				continue;
			}

			// Read the first column (index 0)
			Map<String, Object> rowMap = new HashMap<>();
			Cell cell = row.getCell(index);
			String rowValues = "";
			for (int i = 0; i < headers.size(); i++) {
				if (row.getCell(i) != null) {
					rowValues = rowValues + row.getCell(i).toString() + "#";
				} else {
					rowValues = rowValues + "" + "#";
				}
			}
			if (cell != null) {
				try {
					if (synonym != -1) {
						Cell synonymcell = row.getCell(synonym);
						if (synonymcell != null) {
							String[] syns = synonymcell.toString().split("\\s*\\|\\s*");
							for (String syn : syns) {
								ParsedName parsedName = parsedNames.get(syn);

								if (parsedName != null && parsedName.getCanonical() != null) {

									String canonicalName = parsedName.getCanonical().getSimple();
									List<Object> matches = lookupMatches(matchResults, cell.toString(), canonicalName);
									List<Object> optMatches = new ArrayList<>();
									for (Object match : matches) {
										Long id = ((Integer) ((Map) match).get("id")).longValue();
										Map<String, Object> optMatch = new LinkedHashMap<>();
										optMatch.put("name", ((Map) match).get("name"));
										optMatch.put("rank", ((Map) match).get("rank"));
										optMatch.put("status", ((Map) match).get("status"));
										optMatch.put("position", ((Map) match).get("position"));
										optMatch.put("group_name", ((Map) match).get("group_name"));
										optMatch.put("hierarchy", ((Map) match).get("hierarchy"));
										optMatch.put("id", id);
										optMatch.put("source", cell.toString());
										optMatch.put("acceptedId", ((Map) match).get("accepted_ids"));
										optMatches.add(optMatch);
										optMatch.put("speciesId", speciesIds.get(id));
									}
									synonymMap.put(syn + "#" + cell.toString() + "#" + row.getRowNum(), optMatches);
								}

							}
						}
					}
					ParsedName parsedName = parsedNames.get(cell.toString());

					if (parsedName != null && parsedName.getCanonical() != null) {

						String canonicalName = parsedName.getCanonical().getSimple();
						List<Object> matches = lookupMatches(matchResults, cell.toString(), canonicalName);
						List<Object> optMatches = new ArrayList<>();
						for (Object match : matches) {
							Long id = ((Integer) ((Map) match).get("id")).longValue();
							Map<String, Object> optMatch = new LinkedHashMap<>();
							optMatch.put("name", ((Map) match).get("name"));
							optMatch.put("rank", ((Map) match).get("rank"));
							optMatch.put("status", ((Map) match).get("status"));
							optMatch.put("position", ((Map) match).get("position"));
							optMatch.put("group_name", ((Map) match).get("group_name"));
							optMatch.put("hierarchy", ((Map) match).get("hierarchy"));
							optMatch.put("acceptedId", ((Map) match).get("accepted_ids"));
							optMatch.put("id", id);
							if (cname != -1) {
								Cell cnamecell = row.getCell(cname);
								if (cnamecell != null) {
									List<Object> cnames = (List<Object>) ((Map) match).get("common_names");
									Map<String, Long> cnameMap = new HashMap<>();
									if (cnames != null) {
										for (Object nameEntry : cnames) {
											Map<?, ?> nameMap = (Map<?, ?>) nameEntry;

											Object idObj = nameMap.get("id");
											Object nameObj = nameMap.get("name");
											Object langObj = nameMap.get("language_name");

											if (idObj == null || nameObj == null || langObj == null) {
												logger.warn("Skipping common_names entry with missing field(s): {}",
														nameMap);
												continue;
											}

											Long cnameid = ((Number) idObj).longValue(); // safe for Integer or Long
											String commonName = nameObj.toString().trim();
											String lang = langObj.toString().trim();
											cnameMap.put(commonName + "#" + lang, cnameid);
										}
									}

									// Format: "Lang1: cn1, cn2, cn3 | Lang2: cn1"
									String[] langGroups = cnamecell.toString().split("\\s*\\|\\s*");
									for (String langGroup : langGroups) {
										if (langGroup.trim().isEmpty()) {
											continue; // skip empty segments (e.g. trailing '|')
										}

										String[] cnamedet = langGroup.split("\\s*:\\s*", 2); // limit=2 in case a name
																								// contains ':'
										if (cnamedet.length < 2) {
											logger.warn("Skipping malformed common name entry '{}' in cell for row {}",
													langGroup, row.getRowNum());
											continue;
										}

										String lang = cnamedet[0].trim();
										String[] namesForLang = cnamedet[1].split("\\s*,\\s*");

										for (String rawName : namesForLang) {
											String name = rawName.trim();
											if (name.isEmpty()) {
												continue; // skip "cn1, , cn2" or trailing ','
											}

											Map<String, Object> cnameMatch = new HashMap<>();
											String lookupKey = name + "#" + lang;
											if (cnameMap.containsKey(lookupKey)) {
												cnameMatch.put("name", name);
												cnameMatch.put("lang", lang);
												cnameMatch.put("source", cell.toString());
												cnameMatch.put("id", cnameMap.get(lookupKey));
											}
											commonNameMap.put(
													name + "#" + cell.toString() + "#" + lang + "#" + row.getRowNum(),
													cnameMatch);
										}
									}
								}
							}
							optMatches.add(optMatch);
							optMatch.put("speciesId", speciesIds.get(id));
						}
						rowMap.put(rowValues, optMatches);
						values.add(rowMap);
						for (Integer hierIndex : rankMap.keySet()) {
							Cell hiercell = row.getCell(hierIndex);
							if (hiercell != null) {
								ParsedName parsedHierName = parsedNames.get(hiercell.toString());
								if (parsedHierName != null && parsedHierName.getCanonical() != null) {
									canonicalName = parsedHierName.getCanonical().getSimple();
									if (!matchMap.containsKey(canonicalName)) {
										matches = lookupMatches(matchResults,
												hierFirstCell.getOrDefault(canonicalName, cell.toString()),
												canonicalName);
										optMatches = new ArrayList<>();
										for (Object match : matches) {
											Long id = ((Integer) ((Map) match).get("id")).longValue();
											Map<String, Object> optMatch = new LinkedHashMap<>();
											optMatch.put("name", ((Map) match).get("name"));
											optMatch.put("rank", ((Map) match).get("rank"));
											optMatch.put("status", ((Map) match).get("status"));
											optMatch.put("position", ((Map) match).get("position"));
											optMatch.put("group_name", ((Map) match).get("group_name"));
											optMatch.put("hierarchy", ((Map) match).get("hierarchy"));
											optMatch.put("id", id);
											optMatch.put("source", cell.toString());
											optMatch.put("acceptedId", ((Map) match).get("accepted_ids"));
											optMatches.add(optMatch);
											optMatch.put("speciesId", speciesIds.get(id));
										}
										hierMap.put(hiercell.toString() + "#" + cell.toString() + "#"
												+ rankMap.get(hierIndex) + "#" + row.getRowNum(), optMatches);
										matchMap.put(canonicalName, optMatches);
									} else {
										hierMap.put(
												hiercell.toString() + "#" + cell.toString() + "#"
														+ rankMap.get(hierIndex) + "#" + row.getRowNum(),
												matchMap.get(canonicalName));
									}
								}
							}
						}
						if (optMatches.isEmpty()) {
							if (cname != -1) {
								Cell cnamecell = row.getCell(cname);
								if (cnamecell != null) {
									// Format: "Lang1: cn1, cn2, cn3 | Lang2: cn1"
									String[] langGroups = cnamecell.toString().split("\\s*\\|\\s*");
									for (String langGroup : langGroups) {
										if (langGroup.trim().isEmpty()) {
											continue; // skip empty segments (e.g. trailing '|')
										}

										String[] cnamedet = langGroup.split("\\s*:\\s*", 2); // limit=2 in case a name
																								// contains ':'
										if (cnamedet.length < 2) {
											logger.warn("Skipping malformed common name entry '{}' in cell for row {}",
													langGroup, row.getRowNum());
											continue;
										}

										String lang = cnamedet[0].trim();
										String[] namesForLang = cnamedet[1].split("\\s*,\\s*");

										for (String rawName : namesForLang) {
											String name = rawName.trim();
											if (name.isEmpty()) {
												continue; // skip "cn1, , cn2" or trailing ','
											}

											Map<String, Object> cnameMatch = new HashMap<>();
											commonNameMap.put(
													name + "#" + cell.toString() + "#" + lang + "#" + row.getRowNum(),
													cnameMatch);
										}
									}
								}
							}

						}
					} else {
						if (cname != -1) {
							Cell cnamecell = row.getCell(cname);
							if (cnamecell != null) {
								String[] commonNames = cnamecell.toString().split("\\s*\\|\\s*");
								for (String commonName : commonNames) {
									if (commonName.trim().isEmpty()) {
										continue; // skip empty segments (e.g. trailing ';')
									}
									String[] cnamedet = commonName.split("\\s*:\\s*", 2); // limit=2 in case name
																							// itself contains ':'
									if (cnamedet.length < 2) {
										logger.warn("Skipping malformed common name entry '{}' in cell for row {}",
												commonName, row.getRowNum());
										continue;
									}
									String lang = cnamedet[0].trim();
									String name = cnamedet[1].trim();

									Map<String, Object> cnameMatch = new HashMap<>();
									commonNameMap.put(name + "#" + cell.toString() + "#" + lang + "#" + row.getRowNum(),
											cnameMatch);
								}
							}
						}
						for (Integer hierIndex : rankMap.keySet()) {
							Cell hiercell = row.getCell(hierIndex);
							if (hiercell != null) {
								ParsedName parsedHierName = parsedNames.get(hiercell.toString());
								if (parsedHierName != null && parsedHierName.getCanonical() != null) {
									String canonicalName = parsedHierName.getCanonical().getSimple();
									if (!matchMap.containsKey(canonicalName)) {
										List<Object> matches = lookupMatches(matchResults,
												hierFirstCell.getOrDefault(canonicalName, cell.toString()),
												canonicalName);
										List<Object> optMatches = new ArrayList<>();
										for (Object match : matches) {
											Long id = ((Integer) ((Map) match).get("id")).longValue();
											Map<String, Object> optMatch = new LinkedHashMap<>();
											optMatch.put("name", ((Map) match).get("name"));
											optMatch.put("rank", ((Map) match).get("rank"));
											optMatch.put("status", ((Map) match).get("status"));
											optMatch.put("position", ((Map) match).get("position"));
											optMatch.put("group_name", ((Map) match).get("group_name"));
											optMatch.put("hierarchy", ((Map) match).get("hierarchy"));
											optMatch.put("id", id);
											optMatch.put("source", cell.toString());
											optMatch.put("acceptedId", ((Map) match).get("accepted_ids"));
											optMatches.add(optMatch);
											optMatch.put("speciesId", speciesIds.get(id));
										}
										hierMap.put(hiercell.toString() + "#" + cell.toString() + "#"
												+ rankMap.get(hierIndex) + "#" + row.getRowNum(), optMatches);
										matchMap.put(canonicalName, optMatches);
									} else {
										hierMap.put(
												hiercell.toString() + "#" + cell.toString() + "#"
														+ rankMap.get(hierIndex) + "#" + row.getRowNum(),
												matchMap.get(canonicalName));
									}
								}
							}
						}
						rowMap.put(rowValues, new ArrayList<>());
						values.add(rowMap);
					}
				} catch (Exception e) {
					logger.error(e.getMessage());
				}
			}
		}
		result.setData(values);
		result.setSynonym(synonymMap);
		result.setCname(commonNameMap);
		result.setHierarchy(hierMap);
		workbook.close();
		inputStream.close();
		return result;
	}
	
	@Override
	public TaxonomicNames findSynonymCommonName(Long taxonId) {

		try {
			List<CommonName> commonNames = commonNameSerivce.fetchCommonNameWithLangByTaxonId(taxonId);
			List<TaxonomyDefinition> synonymList = findSynonyms(taxonId);
			return new TaxonomicNames(commonNames, synonymList);
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return null;
	}

	private List<TaxonomyDefinition> findSynonyms(Long taxonId) {
		List<AcceptedSynonym> acceptedSynonymsList = acceptedSynonymDao.findByAccepetdId(taxonId);
		List<TaxonomyDefinition> synonymList = new ArrayList<>();
		if (acceptedSynonymsList != null && !acceptedSynonymsList.isEmpty()) {
			for (AcceptedSynonym synonym : acceptedSynonymsList) {
				TaxonomyDefinition taxonomy = taxonomyDao.findById(synonym.getSynonymId());
				synonymList.add(taxonomy);
			}
		}
		return synonymList;
	}

	@Override
	public List<TaxonomyDefinition> updateAddSynonym(HttpServletRequest request, Long speciesId, Long taxonId,
			SynonymData synonymData) {

		try {

			Boolean isContributor = permissionService.checkIsContributor(request, taxonId);
			if (!isContributor.booleanValue())
				return new ArrayList<>();

			ParsedName parsedName = utilityServiceApi.getNameParsed(synonymData.getName());
			String synonymRank = TaxonomyUtil.getRankForSynonym(parsedName, synonymData.getRank());
			CommonProfile profile = AuthUtil.getProfileFromRequest(request);

			Long userId = Long.parseLong(profile.getId());

			TaxonomyDefinition synonymTaxonomy = null;
			String desc = "";
			String activityType = "";
			Long synonymId = null;
			String name = "";
			TaxonomyDefinition synonymCheck = getLeafMatchedNode(parsedName, synonymRank, TaxonomyStatus.SYNONYM);

			if (synonymData.getId() == null) {
				if (synonymCheck == null) {

					synonymTaxonomy = taxonomyDao.createTaxonomyDefiniiton(parsedName, synonymRank,
							TaxonomyStatus.SYNONYM, TaxonomyPosition.RAW, synonymData.getDataSource(),
							synonymData.getDataSourceId(), userId);
					synonymId = synonymTaxonomy.getId();
					name = synonymTaxonomy.getName();
				} else {
					synonymId = synonymCheck.getId();
					name = synonymCheck.getName();
				}

				AcceptedSynonym acceptedSynonym = acceptedSynonymDao.findByAccpetedIdSynonymId(taxonId, synonymId);
				if (acceptedSynonym == null) {
					acceptedSynonym = new AcceptedSynonym();
					acceptedSynonym.setAcceptedId(taxonId);
					acceptedSynonym.setSynonymId(synonymId);
					acceptedSynonym.setVersion(0L);
					acceptedSynonymDao.save(acceptedSynonym);
				}

				desc = "Added synonym : " + name;

				activityType = "Added synonym";

			} else {

				if (synonymCheck == null) {
					synonymTaxonomy = updateTaxonomyDefinition(synonymData.getId(), parsedName, synonymRank,
							TaxonomyStatus.SYNONYM, TaxonomyPosition.RAW, synonymData.getDataSource(),
							synonymData.getDataSourceId(), userId);
					synonymId = synonymTaxonomy.getId();
					name = synonymTaxonomy.getName();
				} else {
					// delete previous synonym
					synonymId = synonymCheck.getId();
					name = synonymCheck.getName();
					AcceptedSynonym acceptedSynonym = acceptedSynonymDao.findByAccpetedIdSynonymId(taxonId,
							synonymData.getId());
					acceptedSynonymDao.delete(acceptedSynonym);
					TaxonomyDefinition taxnomyDefinition = taxonomyDao.findById(synonymData.getId());
					taxnomyDefinition.setIsDeleted(true);
					taxonomyDao.update(taxnomyDefinition);

					// map the exist synonym
					acceptedSynonym = new AcceptedSynonym();
					acceptedSynonym.setAcceptedId(taxonId);
					acceptedSynonym.setSynonymId(synonymId);
					acceptedSynonym.setVersion(0L);
					acceptedSynonymDao.save(acceptedSynonym);
				}

				desc = "Updated synonym : " + name;
				activityType = "Updated synonym";
			}

			if (speciesId != null) {
				logActivity.logSpeciesActivity(request.getHeader(HttpHeaders.AUTHORIZATION), desc, speciesId, speciesId,
						"species", synonymId, activityType, null);
			} else {
				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, taxonId, taxonId,
						"taxonomy", synonymId, activityType);
			}

			List<Long> taxonIds = new ArrayList<>();
			taxonIds.add(taxonId);
			taxonIds.add(synonymId);
			taxonomyESUpdate.pushToElastic(taxonIds);
			return findSynonyms(taxonId);
		} catch (Exception e) {
			logger.error(e.getMessage());
			e.printStackTrace();
		}
		return new ArrayList<>();
	}

	@Override
	public List<TaxonomyDefinition> deleteSynonym(HttpServletRequest request, Long speciesId, Long taxonId,
			Long synonymId) {
		try {
			Boolean isContributor = permissionService.checkIsContributor(request, taxonId);
			if (!isContributor.booleanValue())
				return new ArrayList<>();
			List<Long> taxonIds = new ArrayList<>();
			AcceptedSynonym acceptedSynonym = acceptedSynonymDao.findByAccpetedIdSynonymId(taxonId, synonymId);
			acceptedSynonymDao.delete(acceptedSynonym);
			TaxonomyDefinition synonym = taxonomyDao.findById(synonymId);
			synonym.setIsDeleted(true);
			taxonIds.add(synonymId);
			synonym = taxonomyDao.update(synonym);
			if (Boolean.TRUE.equals(synonym.getIsDeleted())) {
				esServicesApi.delete("extended_taxon_definition", "_doc", synonym.getId().toString());
			}

			SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
			sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
			String timestamp = sdf.format(new Date());
			TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
			taxonomyData.setTargetId(synonymId);
			if (Boolean.TRUE.equals(synonym.getIsDeleted())) {
				taxonomyData.setDeleteRecoIds(List.of(synonymId));
			}
			taxonomyData.setTimestamp(timestamp);
			taxonomyEventProducer.sendTaxonomyUpdate(taxonomyData, true, false, true);

			String desc = "Deleted synonym : " + synonym.getName();

			if (speciesId != null) {
				logActivity.logSpeciesActivity(request.getHeader(HttpHeaders.AUTHORIZATION), desc, speciesId, speciesId,
						"species", synonym.getId(), "Deleted synonym", null);
			} else {
				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, taxonId, taxonId,
						"taxonomy", synonym.getId(), "Deleted synonym");
			}
			return findSynonyms(taxonId);
		} catch (Exception e) {
			logger.error(e.getMessage());
			e.printStackTrace();
		}
		return new ArrayList<>();
	}

	@SuppressWarnings("unchecked")
	@Override
	public TaxonomySearch getByNameSearch(String scientificName, String rankName) throws ApiException {
		TaxonomySearch taxonomySearch = new TaxonomySearch();
		ParsedName parsedName = utilityServiceApi.getNameParsed(scientificName);
		String canonicalForm = parsedName.getCanonical().getFull();
		List<TaxonomyDefinition> taxonomyDefinitions = taxonomyDao.findByCanonicalForm(canonicalForm, rankName);

		if (taxonomyDefinitions.isEmpty()) {
			Object details = parsedName.getDetails();
			if (details != null && details instanceof LinkedHashMap) {
				Map<String, Object> detailsMap = (Map<String, Object>) details;

				// Handle different detail types based on gnparser swagger specification
				if (detailsMap.containsKey("species")) {
					Map<String, Object> speciesDetail = (Map<String, Object>) detailsMap.get("species");
					if (speciesDetail.containsKey("genus")) {
						canonicalForm = (String) speciesDetail.get("genus");
						taxonomyDefinitions = taxonomyDao.findByCanonicalForm(canonicalForm, TaxonomyUtil.GENUS);
					}
				} else if (detailsMap.containsKey("infraspecies")) {
					Map<String, Object> infraspeciesDetail = (Map<String, Object>) detailsMap.get("infraspecies");
					if (infraspeciesDetail.containsKey("genus")) {
						canonicalForm = (String) infraspeciesDetail.get("genus");
						taxonomyDefinitions = taxonomyDao.findByCanonicalForm(canonicalForm, TaxonomyUtil.GENUS);
					}
				} else if (detailsMap.containsKey("uninomial")) {
					Map<String, Object> uninomialDetail = (Map<String, Object>) detailsMap.get("uninomial");
					if (uninomialDetail.containsKey("value")) {
						canonicalForm = (String) uninomialDetail.get("value");
						taxonomyDefinitions = taxonomyDao.findByCanonicalForm(canonicalForm, TaxonomyUtil.GENUS);
					}
				}

				if (!taxonomyDefinitions.isEmpty()) {
					List<TaxonomyDefinitionAndRegistry> parentMatched = getPathTillRoot(taxonomyDefinitions);
					taxonomySearch.setParentMatched(parentMatched);
				}
			}
		} else {
			List<TaxonomyDefinitionAndRegistry> matched = getPathTillRoot(taxonomyDefinitions);
			taxonomySearch.setMatched(matched);
		}

		return taxonomySearch;
	}

	private List<TaxonomyDefinitionAndRegistry> getPathTillRoot(List<TaxonomyDefinition> taxonomyDefinitions) {
		List<TaxonomyDefinitionAndRegistry> result = new ArrayList<>();
		for (TaxonomyDefinition taxonomyDefinition : taxonomyDefinitions) {
			List<TaxonomyRegistryResponse> taxonomyRegistry = taxonomyRegistryDao
					.getPathToRoot(taxonomyDefinition.getId(), null);
			TaxonomyDefinitionAndRegistry taxonomyDefinitionAndRegistry = new TaxonomyDefinitionAndRegistry(
					taxonomyDefinition, taxonomyRegistry);
			result.add(taxonomyDefinitionAndRegistry);
		}
		return result;
	}

	@Override
	public TaxonomyDefinitionShow updateName(HttpServletRequest request, Long taxonId, String taxonName)
			throws ApiException {
		TaxonomyDefinition taxonomyDefinition;
		try {
			taxonomyDefinition = findById(taxonId);
		} catch (NoResultException e) {
			throw new NoResultException("Not able to find the given taxon");
		}

		ParsedName parsedName = utilityServiceApi.getNameParsed(taxonName);

		String oldName = taxonomyDefinition.getNormalizedForm();

		String name = parsedName.getVerbatim().trim();
		String normalizedName = parsedName.getNormalized();
		String canonicalName = parsedName.getCanonical().getFull();
		String binomialForm = TaxonomyUtil.getBinomialName(canonicalName);
		String italicisedForm = TaxonomyUtil.getItalicisedForm(parsedName, taxonomyDefinition.getRank());
		String authorShip = parsedName.getAuthorship() != null ? parsedName.getAuthorship().getVerbatim() : null;

		taxonomyDefinition.setName(name);
		taxonomyDefinition.setNormalizedForm(normalizedName);
		taxonomyDefinition.setCanonicalForm(canonicalName);
		taxonomyDefinition.setBinomialForm(binomialForm);
		taxonomyDefinition.setItalicisedForm(italicisedForm);
		taxonomyDefinition.setAuthorYear(authorShip);

		taxonomyDefinition = taxonomyDao.update(taxonomyDefinition);

		String desc = "Taxon name updated : " + taxonomyDefinition.getName();

		logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
				taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy", taxonomyDefinition.getId(),
				"Taxon name updated");

		List<Long> taxonIds = taxonomyDao.getAllChildren(taxonId);
		taxonIds.addAll(acceptedSynonymDao.findSynonymIdsByAcceptedIds(taxonIds));

		taxonomyESUpdate.pushToElastic(taxonIds);

		SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
		sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
		String timestamp = sdf.format(new Date());
		TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
		taxonomyData.setTargetId(taxonId);
		taxonomyData.setBinomialForm(binomialForm);
		taxonomyData.setCanonicalForm(taxonomyDefinition.getCanonicalForm());
		taxonomyData.setItalicisedForm(taxonomyDefinition.getItalicisedForm());
		taxonomyData.setName(taxonomyDefinition.getName());
		taxonomyData.setNormalizedName(taxonomyDefinition.getNormalizedForm());
		taxonomyData.setOldName(oldName);
		taxonomyData.setTimestamp(timestamp);

		taxonomyEventProducer.sendTaxonomyUpdate(taxonomyData, true, true, true);
		return getTaxonomyDetails(taxonomyDefinition.getId());

	}

	@Override
	public TaxonomyDefinitionShow updateStatus(HttpServletRequest request, TaxonomyStatusUpdate taxonomyStatusUpdate)
			throws ApiException, TaxonCreationException {

		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		Long userId = Long.parseLong(profile.getId());

		Long taxonId = taxonomyStatusUpdate.getTaxonId();
		TaxonomyStatus taxonomyStatus = taxonomyStatusUpdate.getStatus();
		Map<String, String> hierarchy = taxonomyStatusUpdate.getHierarchy();
		List<Long> newTaxonIds = taxonomyStatusUpdate.getNewTaxonId();

		TaxonomyDefinition taxonomyDefinition;

		try {
			taxonomyDefinition = findById(taxonId);
		} catch (NoResultException e) {
			throw new NoResultException("Not able to find the given taxon");
		}

		String oldRank = taxonomyDefinition.getRank();

		if (taxonomyDefinition.getStatus().equalsIgnoreCase(taxonomyStatus.name())) {

			if (!taxonomyDefinition.getRank().equalsIgnoreCase(taxonomyStatusUpdate.getRank())) {
				if (!taxonomyStatusUpdate.getRank().equalsIgnoreCase("species")
						&& !taxonomyStatusUpdate.getRank().equalsIgnoreCase("infraspecies")) {
					throw new IllegalArgumentException("Can only update rank for species and infraspecies rank");
				}
				String desc = "Taxon rank updated : " + taxonomyDefinition.getRank() + "-->"
						+ taxonomyStatusUpdate.getRank();
				taxonomyDefinition.setRank(taxonomyStatusUpdate.getRank());

				taxonomyDefinition = taxonomyDao.update(taxonomyDefinition);

				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
						taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy", taxonomyDefinition.getId(),
						"Taxon rank updated");
			}
			// Status is not changed so no need to update.
			switch (taxonomyStatus) {
			case ACCEPTED:
				if (hierarchy == null)
					throw new IllegalArgumentException("Hierarchy is required");
				// Add the hierarchy and the node

				Map<String, ParsedName> rankToParsedName = new HashMap<>();
				for (Map.Entry<String, String> e : taxonomyStatusUpdate.getHierarchy().entrySet()) {
					ParsedName parsedName = utilityServiceApi.getNameParsed(e.getValue());
					rankToParsedName.put(e.getKey(), parsedName);
				}

				if (!taxonomyStatusUpdate.getPosition().equals("CLEAN")) {
					List<Rank> ranks = rankService.getAllRank(request);
					TaxonomyPosition position = TaxonomyPosition.fromValue(taxonomyDefinition.getPosition());

					List<Long> taxonIds = new ArrayList<>();

					StringBuilder path = new StringBuilder();
					updateAndCreateHierarchy(request, path, ranks, rankToParsedName, position,
							taxonomyDefinition.getViaDatasource(), taxonomyDefinition.getNameSourceId(), userId);

					TaxonomyRegistry taxoRegistry = taxonomyRegistryDao.findbyTaxonomyId(taxonId, null);
					if (!oldRank.equalsIgnoreCase(taxonomyStatusUpdate.getRank())
							&& taxonomyStatusUpdate.getRank().equalsIgnoreCase("infraspecies")) {
						taxonomyDao.updatePath(path.toString(), taxoRegistry.getPath());
						List<Long> acceptedIds = taxonomyDao.getAllChildren(taxonomyDefinition.getId());
						taxonIds.addAll(acceptedIds);
						taxonIds.addAll(acceptedSynonymDao.findSynonymIdsByAcceptedIds(acceptedIds));
					}
					path.append(".");
					path.append(taxonId);
					if (!taxonomyStatusUpdate.getRank().equalsIgnoreCase("infraspecies")) {
						taxonomyDao.updatePath(path.toString(), taxoRegistry.getPath());
						List<Long> acceptedIds = taxonomyDao.getAllChildren(taxonomyDefinition.getId());
						taxonIds.addAll(acceptedIds);
						taxonIds.addAll(acceptedSynonymDao.findSynonymIdsByAcceptedIds(acceptedIds));
					}
					taxoRegistry.setPath(path.toString());
					if (!oldRank.equalsIgnoreCase(taxonomyStatusUpdate.getRank())) {
						taxoRegistry.setRank(taxonomyStatusUpdate.getRank());
					}
					taxonomyRegistryDao.update(taxoRegistry);

					// Update the elastic for all the accepted name it was associated and the
					// nodetaxoRegistry
					taxonIds.add(taxonId);
					taxonomyESUpdate.pushToElastic(taxonIds);

					String desc = "Taxon hierarchy edited : " + taxonomyDefinition.getName();
					logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
							taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy",
							taxonomyDefinition.getId(), "Taxon hierarchy edited");
				} else {
					List<Rank> ranks = rankService.getAllBreadcrumbRank(request);
					Map<String, ParsedName> contributedHierarchy = new HashMap<>();
					StringBuilder path = new StringBuilder();
					// Still needs elastic update and decsription
					List<Long> taxonIds = new ArrayList<>();
					for (Rank rank : ranks) {
						String rankName = rank.getName();
						ParsedName inputParsedName = rankToParsedName.get(rankName);
						if (inputParsedName != null) {
							contributedHierarchy.put(rankName, inputParsedName);
							TaxonomyDefinition checkTaxonomyDefinition = getHierarchyMatchedNode(inputParsedName,
									rankName, contributedHierarchy);
							if (checkTaxonomyDefinition == null) {
								taxonomyDefinition = taxonomyDao.createTaxonomyDefiniiton(inputParsedName, rankName,
										taxonomyStatus, TaxonomyPosition.CLEAN, null, null, userId);
								if (!taxonIds.contains(taxonomyDefinition.getId())) {
									taxonIds.add(taxonomyDefinition.getId());
								}
								// taxonomy Creation activity
								String desc = "Taxon created : " + taxonomyDefinition.getName();
								logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
										taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy",
										taxonomyDefinition.getId(), "Taxon created");
								path.append(".");
								path.append(taxonomyDefinition.getId());
								if (path.length() > 0 && path.charAt(0) == '.') {
									path.deleteCharAt(0);
								}
								taxonomyRegistryDao.createRegistry(null, path.toString(), rankName,
										taxonomyDefinition.getId(), userId, null);
							} else {
								String taxonPath = taxonomyRegistryDao
										.findbyTaxonomyId(checkTaxonomyDefinition.getId(), null).getPath();
								path.append(".");
								path.append(checkTaxonomyDefinition.getId());
								if (path.length() > 0 && path.charAt(0) == '.') {
									path.deleteCharAt(0);
								}
								if (!taxonPath.equals(path.toString())) {
									List<Long> acceptedIds = taxonomyDao
											.getAllChildren(checkTaxonomyDefinition.getId());
									taxonIds.addAll(acceptedIds);
									taxonIds.addAll(acceptedSynonymDao.findSynonymIdsByAcceptedIds(acceptedIds));
									taxonomyDao.updatePath(path.toString(), taxonPath);
								}
							}
						}

					}
					if (path.length() > 0 && path.charAt(0) == '.') {
						path.deleteCharAt(0);
					}
					TaxonomyRegistry taxoRegistry = taxonomyRegistryDao.findbyTaxonomyId(taxonId, null);
					if (!oldRank.equalsIgnoreCase(taxonomyStatusUpdate.getRank())
							&& taxonomyStatusUpdate.getRank().equalsIgnoreCase("infraspecies")) {
						taxonomyDao.updatePath(path.toString(), taxoRegistry.getPath());
						List<Long> acceptedIds = taxonomyDao.getAllChildren(taxonomyDefinition.getId());
						taxonIds.addAll(acceptedIds);
						taxonIds.addAll(acceptedSynonymDao.findSynonymIdsByAcceptedIds(acceptedIds));
					}
					path.append(".");
					path.append(taxonId);
					if (!taxonomyStatusUpdate.getRank().equalsIgnoreCase("infraspecies")) {
						taxonomyDao.updatePath(path.toString(), taxoRegistry.getPath());
						List<Long> acceptedIds = taxonomyDao.getAllChildren(taxonomyDefinition.getId());
						taxonIds.addAll(acceptedIds);
						taxonIds.addAll(acceptedSynonymDao.findSynonymIdsByAcceptedIds(acceptedIds));
					}
					taxoRegistry.setPath(path.toString());
					if (!oldRank.equalsIgnoreCase(taxonomyStatusUpdate.getRank())) {
						taxoRegistry.setRank(taxonomyStatusUpdate.getRank());
					}
					taxonomyRegistryDao.update(taxoRegistry);
					/*
					 * if(taxonomyStatusUpdate.getRank().equalsIgnoreCase(taxonomyDefinition.getRank
					 * ())) {
					 * taxonIds.addAll(taxonomyDao.getAllChildren(taxonomyDefinition.getId()));
					 * taxonomyDao.updatePath(taxoRegistry.getPath(), path.toString()); }
					 */
					taxonIds.add(taxonId);
					taxonomyESUpdate.pushToElastic(new ArrayList<>(taxonIds));
				}
				SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
				sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
				String timestamp = sdf.format(new Date());

				try {
					TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
					taxonomyData.setTargetId(taxonId);
					taxonomyData.setRank(taxonomyDefinition.getRank());
					taxonomyData.setTimestamp(timestamp);
					List<TaxonomyRegistryResponse> hierar = taxonomyRegistryDao.getPathToRoot(taxonId, null);
					List<Breadcrumb> breadCrumbs = new ArrayList<>();
					for (TaxonomyRegistryResponse crumb : hierar) {
						Breadcrumb breadCrumb = new Breadcrumb();
						breadCrumb.setTaxonId(Long.parseLong(crumb.getId()));
						breadCrumb.setTaxonName(crumb.getName());
						breadCrumb.setTaxonRank(crumb.getRank());
						breadCrumbs.add(breadCrumb);
					}
					taxonomyData.setBreadCrumbs(breadCrumbs);
					esServicesApi.updateAsync(taxonomyData);
				} catch (com.strandls.esmodule.ApiException e) {
					e.printStackTrace();
				}
				break;
			case SYNONYM:
				List<Long> taxonIds = new ArrayList<>();
				taxonIds.add(taxonId);
				taxonomyESUpdate.pushToElastic(taxonIds);
				break;
			default:
				break;
			}
			return getTaxonomyDetails(taxonId);
		}

		String desc = "";
		switch (taxonomyStatus) {
		// Status is changing from synonym to accepted.
		case ACCEPTED:
			if (hierarchy == null)
				throw new IllegalArgumentException("Hierarchy is required");

			// Remove the link with any other accepted name
			List<AcceptedSynonym> acceptedSynonyms = acceptedSynonymDao.findBySynonymId(taxonId);
			for (AcceptedSynonym acceptedSynonym : acceptedSynonyms) {
				acceptedSynonymDao.delete(acceptedSynonym);
			}

			// Add the hierarchy and the node
			Map<String, ParsedName> rankToParsedName = new HashMap<>();
			for (Map.Entry<String, String> e : taxonomyStatusUpdate.getHierarchy().entrySet()) {
				ParsedName parsedName = utilityServiceApi.getNameParsed(e.getValue());
				rankToParsedName.put(e.getKey(), parsedName);
			}
			List<Rank> ranks = rankService.getAllRank(request);
			TaxonomyPosition position = TaxonomyPosition.fromValue(taxonomyDefinition.getPosition());

			StringBuilder path = new StringBuilder();
			updateAndCreateHierarchy(request, path, ranks, rankToParsedName, position,
					taxonomyDefinition.getViaDatasource(), taxonomyDefinition.getNameSourceId(), userId);

			// Update the tree and add to the registry
			path.append(".");
			path.append(taxonId);
			taxonomyRegistryDao.createRegistry(null, path.toString(), taxonomyDefinition.getRank(), taxonId, userId,
					null);

			// Update the status
			taxonomyDefinition.setStatus(TaxonomyStatus.ACCEPTED.name());
			taxonomyDefinition = update(taxonomyDefinition);

			// adding desc for activity
			desc = "Taxon status updated : " + TaxonomyStatus.SYNONYM.name() + "-->" + TaxonomyStatus.ACCEPTED.name();

			// Update the elastic for all the accepted name it was associated and the node
			List<Long> taxonIds = new ArrayList<>();
			taxonIds.add(taxonId);
			taxonomyESUpdate.pushToElastic(taxonIds);

			SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
			sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
			String timestamp = sdf.format(new Date());

			TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
			taxonomyData.setTargetId(taxonId);
			taxonomyData.setStatus(taxonomyDefinition.getStatus());
			taxonomyData.setTimestamp(timestamp);
			List<TaxonomyRegistryResponse> hierar = taxonomyRegistryDao.getPathToRoot(taxonId, null);
			List<Breadcrumb> breadCrumbs = new ArrayList<>();
			for (TaxonomyRegistryResponse crumb : hierar) {
				Breadcrumb breadCrumb = new Breadcrumb();
				breadCrumb.setTaxonId(Long.parseLong(crumb.getId()));
				breadCrumb.setTaxonName(crumb.getName());
				breadCrumb.setTaxonRank(crumb.getRank());
				breadCrumbs.add(breadCrumb);
			}
			taxonomyData.setBreadCrumbs(breadCrumbs);
			taxonomyEventProducer.sendTaxonomyUpdate(taxonomyData, true, true, false);

			break;
		// status is changing from accepted to synonym
		case SYNONYM:
			if (newTaxonIds == null || newTaxonIds.isEmpty())
				throw new IllegalArgumentException("New taxonomy is required to assign all the children");

			// Taking the first candidate for moving all the children
			Long newTaxonId = newTaxonIds.get(0);
			TaxonomyDefinition acceptedTaxonomy = taxonomyDao.findById(newTaxonId);

			if (acceptedTaxonomy == null)
				throw new IllegalArgumentException("Could not find the accepted taxonomy with the Id you provided");

			taxonomyDefinition.setStatus(TaxonomyStatus.SYNONYM.name());

			// Taxonomy Id to be updated for elastic search
			taxonIds = taxonomyDao.getAllChildren(taxonId);
			if (taxonIds.size() > 1)
				throw new IllegalArgumentException(
						"This name cannot be converted to a synonym because it has child taxa");
			acceptedSynonyms = acceptedSynonymDao.findByAccepetdId(taxonId);
			List<Long> synonymIds = new ArrayList<>();
			for (AcceptedSynonym acceptedSynonym : acceptedSynonyms) {
				taxonIds.add(acceptedSynonym.getSynonymId());
				synonymIds.add(acceptedSynonym.getSynonymId());
			}
			taxonIds.add(newTaxonId);

			// Make relevant update to the database.
			TaxonomyRegistry oldTaxonomyRegistry = taxonomyRegistryDao.findbyTaxonomyId(taxonId, null);
			TaxonomyRegistry newTaxonomyRegistry = taxonomyRegistryDao.findbyTaxonomyId(newTaxonId, null);
			taxonomyDao.updateStatusToSynonymInDB(newTaxonomyRegistry, oldTaxonomyRegistry);

			// Update the status for given taxon node.
			taxonomyDefinition = update(taxonomyDefinition);

			// activity description
			desc = "Taxon status updated : " + TaxonomyStatus.ACCEPTED.name() + "-->" + TaxonomyStatus.SYNONYM.name();

			// Update elastic search for the taxon
			taxonomyESUpdate.pushToElastic(taxonIds);

			sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
			sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
			timestamp = sdf.format(new Date());

			taxonomyData = new TaxonomyUpdateData();
			taxonomyData.setTargetId(taxonId);
			taxonomyData.setStatus(taxonomyDefinition.getStatus());
			taxonomyData.setTimestamp(timestamp);
			taxonomyData.setTransferSynonymIds(synonymIds);
			taxonomyData.setNewId(newTaxonId);
			hierar = taxonomyRegistryDao.getPathToRoot(newTaxonId, null);
			breadCrumbs = new ArrayList<>();
			for (TaxonomyRegistryResponse crumb : hierar) {
				Breadcrumb breadCrumb = new Breadcrumb();
				breadCrumb.setTaxonId(Long.parseLong(crumb.getId()));
				breadCrumb.setTaxonName(crumb.getName());
				breadCrumb.setTaxonRank(crumb.getRank());
				breadCrumbs.add(breadCrumb);
			}
			taxonomyData.setAcceptedBreadCrumbs(breadCrumbs);
			taxonomyEventProducer.sendTaxonomyUpdate(taxonomyData, true, true, false);

			break;

		default:
			logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
					taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy", taxonomyDefinition.getId(),
					"Taxon status updated");
			break;
		}

		return getTaxonomyDetails(taxonomyDefinition.getId());
	}

	@Override
	public TaxonomyDefinitionShow updatePosition(HttpServletRequest request,
			TaxonomyPositionUpdate taxonomyPositionUpdate) {

		Long taxonId = taxonomyPositionUpdate.getTaxonId();
		TaxonomyPosition position = taxonomyPositionUpdate.getPosition();

		TaxonomyDefinition taxonomyDefinition = findById(taxonId);

		if (!position.name().equals(taxonomyDefinition.getPosition())) {
			String oldPosition = taxonomyDefinition.getPosition();
			taxonomyDefinition.setPosition(position.name());
			taxonomyDefinition = update(taxonomyDefinition);

			String desc = "Taxon position updated  : " + oldPosition + "-->" + position.name();
			logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
					taxonomyDefinition.getId(), taxonomyDefinition.getId(), "taxonomy", taxonomyDefinition.getId(),
					"Taxon position updated");

			SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
			sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
			String timestamp = sdf.format(new Date());

			List<Long> taxonIds = new ArrayList<>();
			taxonIds.add(taxonId);

			taxonomyESUpdate.pushToElastic(taxonIds);

			try {
				TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
				taxonomyData.setTargetId(taxonId);
				taxonomyData.setPosition(taxonomyDefinition.getPosition());
				taxonomyData.setTimestamp(timestamp);
				taxonomyData.setBreadCrumbs(null);
				esServicesApi.updateAsync(taxonomyData);
			} catch (com.strandls.esmodule.ApiException e) {
				e.printStackTrace();
			}
		}

		return getTaxonomyDetails(taxonomyDefinition.getId());
	}

	@Override
	public TaxonomyNameListResponse getTaxonomyNameList(Long taxonId, Long classificationId, String rankListString,
			String statusListString, String positionListString, Integer limit, Integer offset) throws IOException {

		// Verify the rank, add only lower case of it
		List<String> rankList = new ArrayList<>();
		if (rankListString == null || "".equals(rankListString))
			rankList = rankService.getAllRankNames();
		else {
			for (String rank : rankListString.split(","))
				rankList.add(rank.toLowerCase().trim());
		}

		// Verify and construct list of status
		List<String> statusList = TaxonomyStatus.getAllOrSpecified(statusListString);

		// verify and construct list of position
		List<String> positionList = TaxonomyPosition.getAllOrSpecified(positionListString);

		// Get the result based on query
		return taxonomyDao.getTaxonomyNameList(taxonId, classificationId, rankList, statusList, positionList, limit,
				offset);
	}

	@Override
	public Activity logComment(HttpServletRequest request, CommentLoggingData loggingData) {
		try {
			activityService = headers.addActivityHeader(activityService, request.getHeader(HttpHeaders.AUTHORIZATION));
			return activityService.addComment("taxonomy", loggingData);
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return null;
	}

	@Override
	public TaxonomyDefinition transferSynonyms(HttpServletRequest request, Long taxonId, Long prevTaxonId,
			List<Long> synonymIds, Boolean selectAll) {
		try {
			if (taxonId == null) {
				throw new IllegalArgumentException("Target taxon ID is required");
			}
			if (prevTaxonId == taxonId) {
				return findById(prevTaxonId);
			}
			acceptedSynonymDao.bulkSynonymTransfer(synonymIds, taxonId);
			TaxonomyDefinition newTaxonDetails = findById(taxonId);
			List<Long> taxonIds = new ArrayList<>();
			taxonIds.add(taxonId);
			taxonIds.add(prevTaxonId);
			List<Object> synonymDetails = new ArrayList<>();
			List<TaxonomyDefinition> synonyms = taxonomyDao.findBySynonymIds(synonymIds);
			for (TaxonomyDefinition synonym : synonyms) {
				synonymDetails.add(synonym);
				taxonIds.add(synonym.getId());
				String desc = "Deleted synonym : " + synonym.getName();
				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, prevTaxonId,
						prevTaxonId, "taxonomy", synonym.getId(), "Deleted synonym");
				desc = "Added synonym : " + synonym.getName();

				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, taxonId, taxonId,
						"taxonomy", synonym.getId(), "Added synonym");

				desc = "Transferred synonym to : " + newTaxonDetails.getName();
				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, synonym.getId(),
						synonym.getId(), "taxonomy", newTaxonDetails.getId(), "Transferred synonynm");
			}
			taxonomyESUpdate.pushToElastic(taxonIds);

			SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
			sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
			String timestamp = sdf.format(new Date());
			TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
			taxonomyData.setTargetId(prevTaxonId);
			taxonomyData.setTimestamp(timestamp);
			taxonomyData.setTransferSynonymIds(synonymIds);
			taxonomyData.setSynonyms(synonymDetails);
			taxonomyData.setNewId(taxonId);
			List<TaxonomyRegistryResponse> hierar = taxonomyRegistryDao.getPathToRoot(taxonId, null);
			ArrayList<Breadcrumb> breadCrumbs = new ArrayList<>();
			for (TaxonomyRegistryResponse crumb : hierar) {
				Breadcrumb breadCrumb = new Breadcrumb();
				breadCrumb.setTaxonId(Long.parseLong(crumb.getId()));
				breadCrumb.setTaxonName(crumb.getName());
				breadCrumb.setTaxonRank(crumb.getRank());
				breadCrumbs.add(breadCrumb);
			}
			taxonomyData.setAcceptedBreadCrumbs(breadCrumbs);
			taxonomyEventProducer.sendTaxonomyUpdate(taxonomyData, true, true, false);

		} catch (

		Exception e) {
			logger.error(e.getMessage());
		}
		return

		findById(prevTaxonId);
	}

	@Override
	public TaxonomyDefinition transferCommonNames(HttpServletRequest request, Long taxonId, Long prevTaxonId,
			List<Long> commonNameIds, Boolean selectAll) {
		try {

			if (taxonId == null) {
				throw new IllegalArgumentException("Target taxon ID is required");
			}
			if (prevTaxonId == taxonId) {
				return findById(prevTaxonId);
			}

			if (commonNameIds == null || commonNameIds.isEmpty()) {
				if (selectAll) {
					List<CommonName> commonNames = commonNameDao.fetchByTaxonId(prevTaxonId);
					commonNameDao.allCommonNameTransfer(prevTaxonId, taxonId);
					TaxonomyDefinition newTaxonDetails = findById(taxonId);

					List<Long> taxonIds = new ArrayList<>();
					taxonIds.add(taxonId);
					taxonIds.add(prevTaxonId);
					for (CommonName commonName : commonNames) {
						taxonIds.add(commonName.getId());
						String desc = "Deleted common name : " + commonName.getName();
						logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc,
								prevTaxonId, prevTaxonId, "taxonomy", commonName.getId(), "Deleted common name");
						desc = "Added common name : " + commonName.getName();

						logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, taxonId,
								taxonId, "taxonomy", commonName.getId(), "Added common name");
					}
					taxonomyESUpdate.pushToElastic(taxonIds);

					return newTaxonDetails;
				}
				throw new IllegalArgumentException("No common names selected for transfer");
			}

			commonNameDao.bulkCommonNameTransfer(commonNameIds, taxonId);
			TaxonomyDefinition newTaxonDetails = findById(taxonId);
			List<Long> taxonIds = new ArrayList<>();
			taxonIds.add(taxonId);
			taxonIds.add(prevTaxonId);
			List<CommonName> commonNames = commonNameDao.findByCommonNameIds(commonNameIds);
			for (CommonName commonName : commonNames) {
				taxonIds.add(commonName.getId());
				String desc = "Deleted common name : " + commonName.getName();
				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, prevTaxonId,
						prevTaxonId, "taxonomy", commonName.getId(), "Deleted common name");
				desc = "Added common name : " + commonName.getName();

				logActivity.logTaxonomyActivities(request.getHeader(HttpHeaders.AUTHORIZATION), desc, taxonId, taxonId,
						"taxonomy", commonName.getId(), "Added common name");
			}
			taxonomyESUpdate.pushToElastic(taxonIds);
			SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
			sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
			String timestamp = sdf.format(new Date());

			List<Object> objectList = new ArrayList<>(commonNames);

			try {
				TaxonomyUpdateData taxonomyData = new TaxonomyUpdateData();
				taxonomyData.setTargetId(taxonId);
				taxonomyData.setTimestamp(timestamp);
				taxonomyData.setCommonNames(objectList);
				esServicesApi.updateAsync(taxonomyData);
			} catch (com.strandls.esmodule.ApiException e) {
				e.printStackTrace();
			}

			return newTaxonDetails;
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return findById(prevTaxonId);
	}

	// Given Names sheet columns (0-based) read by position. Keep in step with the export
	// in biodiv-ui name-matching/index.tsx: ScientificName 0, TaxonConceptId 1,
	// GroupName 2, SpeciesId 3, MatchedName 4, MatchedStatus 5, MatchedPosition 6,
	// MatchedHierarchy 7, MatchedRank 8, MatchedAcceptedId 9, MatchedAcceptedName 10,
	// TargetStatus 11, TargetPosition 12, TargetRank 13, TargetAcceptedId 14, NameAction 15.
	private static final int GIVEN_TARGET_STATUS_COL = 11;
	private static final int GIVEN_TARGET_POSITION_COL = 12;
	private static final int GIVEN_TARGET_RANK_COL = 13;
	private static final int GIVEN_TARGET_ACCEPTED_ID_COL = 14;
	private static final int GIVEN_NAME_ACTION_COL = 15;

	/** Cell as trimmed text (numbers without ".0"), or null when missing/blank. */
	private static String cellText(Cell cell) {
		if (cell == null) {
			return null;
		}
		String value = cell.getCellType() == CellType.NUMERIC
				? NumberToTextConverter.toText(cell.getNumericCellValue())
				: cell.toString();
		value = value.trim();
		return value.isEmpty() ? null : value;
	}

	/**
	 * True when two cells hold the same value. Compares the text, not the Cell
	 * objects ("!=" on two cells is always true). Numbers are compared as
	 * numbers ("123" equals "123.0"); text is compared ignoring case.
	 */
	private static boolean sameCellValue(Cell a, Cell b) {
		String x = normalizedCellText(a);
		String y = normalizedCellText(b);
		return x == null ? y == null : x.equals(y);
	}

	private static String normalizedCellText(Cell cell) {
		String value = cellText(cell);
		if (value == null || "null".equalsIgnoreCase(value)) {
			return null;
		}
		try {
			return NumberToTextConverter.toText(Double.parseDouble(value));
		} catch (NumberFormatException e) {
			return value.toUpperCase();
		}
	}

	/**
	 * Copies the name source ID / via datasource / match ID / match database name
	 * from a Given Names row. {@code cols} holds the 0-based column of each, in that
	 * order; a null column was not mapped and leaves that value empty.
	 */
	private static void setTargetSource(BatchUpload assign, Row row, Integer[] cols) {
		assign.setTargetNameSourceId(cols[0] != null ? cellText(row.getCell(cols[0])) : null);
		assign.setTargetViaDatasource(cols[1] != null ? cellText(row.getCell(cols[1])) : null);
		assign.setTargetMatchId(cols[2] != null ? cellText(row.getCell(cols[2])) : null);
		assign.setTargetMatchDatabaseName(cols[3] != null ? cellText(row.getCell(cols[3])) : null);
	}

	/** True when any of the name source / match values was filled in for this row. */
	private static boolean hasTargetSource(BatchUpload assign) {
		return assign.getTargetNameSourceId() != null || assign.getTargetViaDatasource() != null
				|| assign.getTargetMatchId() != null || assign.getTargetMatchDatabaseName() != null;
	}

	@Override
	public List<BatchUpload> assignUpload(HttpServletRequest request, FormDataBodyPart filePart) throws IOException {
		return assignUpload(request, filePart, null, null, null, null);
	}

	@Override
	public List<BatchUpload> assignUpload(HttpServletRequest request, FormDataBodyPart filePart,
			Integer nameSourceIdCol, Integer viaDatasourceCol, Integer matchIdCol, Integer matchDatabaseNameCol)
			throws IOException {
		// Columns chosen in the batch upload column mapping (optional; null = not mapped)
		Integer[] targetSourceCols = { nameSourceIdCol, viaDatasourceCol, matchIdCol, matchDatabaseNameCol };
		InputStream inputStream = filePart.getValueAs(InputStream.class);
		Workbook workbook = new XSSFWorkbook(inputStream);
		List<BatchUpload> result = new ArrayList<>();
		Map<Integer, List<String>> synonymMap = new HashMap<>();
		Map<Integer, List<String>> cnameMap = new HashMap<>();
		Map<Integer, Map<String, String>> hierMap = new HashMap<>();
		Map<Integer, List<String>> positionMap = new HashMap<>();
		Sheet sheet = workbook.getSheetAt(0);
		List<Rank> ranks = rankService.getAllRank(request);
		if (1 < workbook.getNumberOfSheets()) {
			Sheet synonyms = workbook.getSheetAt(1);
			for (Row syn : synonyms) {
				if (syn.getRowNum() == 0)
					continue;
				Cell nameCell = syn.getCell(0);
				Cell indexCell = syn.getCell(2);

				if (nameCell != null && indexCell != null) {
					String name = nameCell.getStringCellValue();
					int index = Integer.valueOf(indexCell.toString());

					Cell positionCell = syn.getCell(9);

					// name|TaxonConceptId|Status|Position|Rank|AcceptedId

					synonymMap.computeIfAbsent(index, k -> new ArrayList<>()).add(name + "|"
							+ (String.valueOf(syn.getCell(3)).equals("CREATE") ? String.valueOf(syn.getCell(3))
									: NumberToTextConverter.toText(syn.getCell(3).getNumericCellValue()))
							+ "|" + (String.valueOf(syn.getCell(6)).equals("SYNONYM") ? "" : "#")
							+ String.valueOf(syn.getCell(6)) + "|" + String.valueOf(syn.getCell(7))
							+ (positionCell != null && !String.valueOf(positionCell).equals("")
									&& positionCell != syn.getCell(7) ? "#" + String.valueOf(positionCell) : "")
							+ "|" + String.valueOf(syn.getCell(10)).toLowerCase() + "|"
							+ String.valueOf(syn.getCell(11)));
				}
			}
		}

		if (2 < workbook.getNumberOfSheets()) {
			Sheet cnames = workbook.getSheetAt(2);
			for (Row cn : cnames) {
				if (cn.getRowNum() == 0)
					continue;
				Cell nameCell = cn.getCell(0);
				Cell indexCell = cn.getCell(2);

				if (nameCell != null && indexCell != null) {
					String name = nameCell.getStringCellValue();
					int index = Integer.valueOf(indexCell.toString());

					// name|CommonnameId|Language|Preffered

					cnameMap.computeIfAbsent(index, k -> new ArrayList<>())
							.add(name + "|" + String.valueOf(cn.getCell(3)) + "|" + String.valueOf(cn.getCell(4))
									+ (cn.getCell(5) != null && !String.valueOf(cn.getCell(5)).equals("")
											? "|" + String.valueOf(cn.getCell(5))
											: ""));
				}
			}
		}

		if (3 < workbook.getNumberOfSheets()) {
			Sheet hier = workbook.getSheetAt(3);

			for (Row h : hier) {
				if (h.getRowNum() == 0)
					continue;

				Cell parentCell = h.getCell(2);
				Cell indexCell = h.getCell(1);

				Cell hPositionCell = h.getCell(8);
				Cell targetPositionCell = h.getCell(10);

				String hPosition = hPositionCell == null ? null : hPositionCell.toString().trim();
				String targetPosition = targetPositionCell == null ? null : targetPositionCell.toString().trim();

				if (indexCell != null && parentCell != null) {
					int index = Integer.valueOf(indexCell.toString());
					Cell taxonIdCell = workbook.getSheetAt(0).getRow(index).getCell(1);

					String value = String.valueOf(h.getCell(9));
					Cell statusCell = workbook.getSheetAt(0).getRow(index).getCell(GIVEN_TARGET_STATUS_COL);
					Cell matchedStatusCell = workbook.getSheetAt(0).getRow(index).getCell(5);

					Cell positionCell = workbook.getSheetAt(0).getRow(index).getCell(GIVEN_TARGET_POSITION_COL);
					Cell matchedPositionCell = workbook.getSheetAt(0).getRow(index).getCell(6);
					if (positionCell != null && positionCell != matchedPositionCell) {
						matchedPositionCell = positionCell;
					}

					// Rank and hierarchy

					if (String.valueOf(taxonIdCell) == null) {

						hierMap.computeIfAbsent(index, k -> new HashMap<>()).put(
								String.valueOf(h.getCell(2)).toLowerCase(),
								value != "null" ? value : "#" + String.valueOf(h.getCell(3)));
					} else if (statusCell != null && statusCell != matchedStatusCell
							&& String.valueOf(statusCell).equals("ACCEPTED")) {
						hierMap.computeIfAbsent(index, k -> new HashMap<>()).put(
								String.valueOf(h.getCell(2)).toLowerCase(),
								value != "null" ? value : "#" + String.valueOf(h.getCell(3)));
					}

					// Position change on a taxon in this row's hierarchy: "Name|id|OLD#NEW".
					// Only for taxa that already exist: an unmatched rank has TaxonConceptId
					// "CREATE" (or blank) and gets its position from the given name when created.
					// The id is read with cellText so number and text cells both work.
					String hTaxonId = cellText(h.getCell(4));
					if (targetPosition != null && !targetPosition.isEmpty()
							&& !targetPosition.equalsIgnoreCase(hPosition) && hTaxonId != null
							&& !"CREATE".equalsIgnoreCase(hTaxonId)) {
						positionMap.computeIfAbsent(index, k -> new ArrayList<>())
								.add(String.valueOf(h.getCell(3)) + "|" + hTaxonId + "|" + hPosition + "#"
										+ targetPosition);
					}
				}
			}
		}

		List<String> updateHier = new ArrayList<>();
		for (Row row : sheet) {
			if (row.getRowNum() == 0) {
				continue;
			}
			Cell cell = row.getCell(0);
			if (cell != null) {
				Cell taxonCell = row.getCell(1);
				Cell actionCell = row.getCell(GIVEN_NAME_ACTION_COL);
				if (taxonCell != null && !String.valueOf(actionCell).equals("create")) {
					// Update given name
					BatchUpload assign = new BatchUpload();
					assign.setScientificName(String.valueOf(cell));
					assign.setTaxonId(String.valueOf(taxonCell));
					Boolean update = false;
					Boolean validate = true;
					Cell statusCell = row.getCell(GIVEN_TARGET_STATUS_COL);
					Cell matchedStatusCell = row.getCell(5);
					Cell acceptedCell = row.getCell(GIVEN_TARGET_ACCEPTED_ID_COL);
					Cell positionCell = row.getCell(GIVEN_TARGET_POSITION_COL);
					Cell matchedPositionCell = row.getCell(6);
					Cell rankCell = row.getCell(8);
					String position = "";
					if (positionCell != null && !String.valueOf(positionCell).equals("")
							&& !sameCellValue(positionCell, matchedPositionCell)) {
						assign.setPosition(String.valueOf(matchedPositionCell) + "#" + String.valueOf(positionCell));
						position = String.valueOf(positionCell);
						update = true;
					} else {
						position = String.valueOf(matchedPositionCell);
						assign.setPosition(String.valueOf(matchedPositionCell));
					}
					if (statusCell != null && !String.valueOf(statusCell).equals("")
							&& !sameCellValue(statusCell, matchedStatusCell)) {
						if (String.valueOf(statusCell).equals("SYNONYM")) {
							if (acceptedCell != null) {
								assign.setStatus(String.valueOf(matchedStatusCell) + "#" + String.valueOf(statusCell)
										+ "#" + String.valueOf(acceptedCell));
							} else {
								assign.setStatus(String.valueOf(matchedStatusCell) + "#" + String.valueOf(statusCell));
								assign.setError("Cannot change from accepted to synonym without accepted Id");
								validate = false;
							}
						} else if (position.equals("CLEAN")) {
							Map<String, String> uh = new HashMap<>();
							assign.setStatus(String.valueOf(matchedStatusCell) + "#" + String.valueOf(statusCell));
							validate = false;
							String hierarchy = "";
							for (Rank rank : ranks.reversed()) {
								if (rankCell.toString().toLowerCase().equals(rank.getName())) {
									hierarchy = hierarchy + ";" + rank.getName() + ":" + row.getCell(4) + "#"
											+ NumberToTextConverter.toText(taxonCell.getNumericCellValue());
									break;
								}
								if (hierMap.containsKey(row.getRowNum())) {
									if (hierMap.get(row.getRowNum()).containsKey(rank.getName())) {
										String stored = hierMap.get(row.getRowNum()).get(rank.getName()).replace("|",
												";");
										if (!hierMap.get(row.getRowNum()).get(rank.getName()).startsWith("#")) {
											if (hierarchy.isEmpty()) {
												hierarchy = hierarchy + hierMap.get(row.getRowNum()).get(rank.getName())
														.replace("|", ";");
											} else {
												String[] names = hierMap.get(row.getRowNum()).get(rank.getName())
														.split("\\|");
												hierarchy = hierarchy + ";" + names[names.length - 1];
												String id = names[names.length - 1].split(":")[1].split("#")[1];

												if (!hierarchy.equals(stored) || updateHier.contains(id)) {
													updateHier.add(id);
													uh.put(id, hierarchy);
												}
											}
											validate = true;
										} else {
											hierarchy = hierarchy + ";" + rank.getName() + ":"
													+ hierMap.get(row.getRowNum()).get(rank.getName()).substring(1)
													+ "#";
										}
									} else if (validate == true && rank.getIsRequired()) {
										hierarchy = "";
										System.out.println("Missing hierarchy " + rank.getName());
										assign.setError("Missing hierarchy for " + rank.getName());
										validate = false;
										break;
									}
								}
							}
							if (!validate) {
								// assign.setError("Provide complete hierarchy for clean list");
							} else if (!uh.isEmpty()) {
								assign.setUpdateHier(uh);
							}

							if (validate) {
								assign.setHierarchy(hierarchy);
							}
						} else {
							validate = false;
							List<String> create = new ArrayList<>();
							String hierarchy = "";
							for (Rank rank : ranks) {
								if (rankCell.toString().toLowerCase().equals(rank.getName())) {
									validate = true;
								} else if (validate == true && rank.getIsRequired() == true) {
									if (hierMap.containsKey(row.getRowNum())) {
										if (hierMap.get(row.getRowNum()).containsKey(rank.getName())) {
											if (!hierMap.get(row.getRowNum()).get(rank.getName()).startsWith("#")) {
												hierarchy = hierarchy + hierMap.get(row.getRowNum()).get(rank.getName())
														.replace("|", ";");
												break;
											} else {
												create.add(rank.getName() + ":"
														+ hierMap.get(row.getRowNum()).get(rank.getName()).substring(1)
														+ "#");
											}
										} else {
											assign.setError("Cannot change to accepted without " + rank.getName());
											validate = false;
											break;
										}
									} else {
										assign.setError("Cannot change to accepted without " + rank.getName());
										validate = false;
										break;
									}
								}
							}
							for (String c : create.reversed()) {
								hierarchy = hierarchy + ";" + c;
							}
							String hierarchylast = ";" + rankCell.toString().toLowerCase() + ":" + row.getCell(4) + "#"
									+ NumberToTextConverter.toText(taxonCell.getNumericCellValue());
							assign.setHierarchy(hierarchy + hierarchylast);
							assign.setStatus(String.valueOf(matchedStatusCell) + "#" + String.valueOf(statusCell));
						}
						update = true;
					} else {
						assign.setStatus(String.valueOf(matchedStatusCell));
					}
					Cell matchedAcceptedId = row.getCell(9);
					if (matchedAcceptedId != null && acceptedCell != null && !String.valueOf(acceptedCell).equals("")
							&& !sameCellValue(acceptedCell, matchedAcceptedId)) {
						assign.setAcceptedId(String.valueOf(matchedAcceptedId) + "#"
								+ NumberToTextConverter.toText(acceptedCell.getNumericCellValue()));
						update = true;
					} else if (matchedAcceptedId != null) {
						assign.setAcceptedId(String.valueOf(matchedAcceptedId));
					}
					Cell sourceCell = row.getCell(4);
					if ((sourceCell != null && !String.valueOf(sourceCell).equals(""))
							&& !String.valueOf(sourceCell).trim().equals(String.valueOf(cell).trim())
							&& String.valueOf(actionCell).equals("update")) {
						assign.setScientificName(String.valueOf(sourceCell)
								+ (String.valueOf(cell).equals("") ? "" : "#" + String.valueOf(cell)));
						update = true;
					}
					if (assign.getHierarchy() == null) {
						assign.setHierarchy(String.valueOf(row.getCell(7)).replace("|", ";"));
					}
					// Name source ID / via datasource / match ID / match database name from the
					// mapped columns: any filled-in value is saved, so the row is an update
					setTargetSource(assign, row, targetSourceCols);
					if (hasTargetSource(assign)) {
						update = true;
					}
					if (!validate) {
						assign.setAction("ERROR");
					} else {
						if (update) {
							assign.setAction("UPDATE");
						} else {
							assign.setAction("NOOP");
						}
					}
					assign.setSpeciesId(row.getCell(3) != null ? String.valueOf(row.getCell(3)) : null);
					assign.setSynonyms(synonymMap.get(row.getRowNum()));
					assign.setCommonNames(cnameMap.get(row.getRowNum()));
					if (positionMap.containsKey(row.getRowNum())) {
						assign.setPositionHier(positionMap.get(row.getRowNum()));
					}
					result.add(assign);
				} else {
					// Create
					BatchUpload assign = new BatchUpload();
					assign.setScientificName(String.valueOf(cell));
					// assign.setTaxonId(String.valueOf(taxonCell));
					assign.setStatus(String.valueOf(row.getCell(GIVEN_TARGET_STATUS_COL)));
					assign.setPosition(String.valueOf(row.getCell(GIVEN_TARGET_POSITION_COL)));
					assign.setHierarchy(String.valueOf(row.getCell(7)).replace("|", ";"));
					Cell rankCell = row.getCell(GIVEN_TARGET_RANK_COL);
					if (rankCell == null) {
						assign.setAction("ERROR");
						assign.setError("Cannot create without rank.");
					} else if (String.valueOf(row.getCell(GIVEN_TARGET_STATUS_COL)).equals("SYNONYM")) {
						Cell acceptedId = row.getCell(GIVEN_TARGET_ACCEPTED_ID_COL);
						if (acceptedId == null) {
							assign.setAction("ERROR");
							assign.setError("Cannot create without acceptedId");
						} else {
							assign.setAcceptedId(String.valueOf(acceptedId));
							assign.setAction("CREATE");
							assign.setRank(String.valueOf(rankCell).toLowerCase());
						}
					} else if (String.valueOf(row.getCell(GIVEN_TARGET_STATUS_COL)).equals("ACCEPTED")) {
						Boolean validate = false;
						List<String> create = new ArrayList<>();
						String hierarchy = "";
						for (Rank rank : ranks) {
							if (rankCell.toString().toLowerCase().equals(rank.getName())) {
								validate = true;
							} else if (validate == true && rank.getIsRequired() == true) {
								if (hierMap.containsKey(row.getRowNum())) {
									if (hierMap.get(row.getRowNum()).containsKey(rank.getName())) {
										if (!hierMap.get(row.getRowNum()).get(rank.getName()).startsWith("#")) {
											hierarchy = hierarchy + hierMap.get(row.getRowNum()).get(rank.getName())
													.replace("|", ";");
											break;
										} else {
											create.add(rank.getName() + ":"
													+ hierMap.get(row.getRowNum()).get(rank.getName()).substring(1)
													+ "#");
										}
									} else {
										assign.setError("Hierarchy for " + rank.getName() + " is not present");
										validate = false;
										break;
									}
								} else {
									assign.setError("Hierarchy for " + rank.getName() + " is not present");
									validate = false;
									break;
								}
							}
						}
						for (String c : create.reversed()) {
							hierarchy = hierarchy + ";" + c;
						}
						String hierarchylast = ";" + rankCell.toString().toLowerCase() + ":" + String.valueOf(cell)
								+ "#";
						assign.setHierarchy(hierarchy + hierarchylast);
						assign.setAction(validate ? "CREATE" : "ERROR");
					}
					assign.setSynonyms(synonymMap.get(row.getRowNum()));
					assign.setCommonNames(cnameMap.get(row.getRowNum()));
					if (positionMap.containsKey(row.getRowNum())) {
						assign.setPositionHier(positionMap.get(row.getRowNum()));
					}
					setTargetSource(assign, row, targetSourceCols);
					result.add(assign);
				}
			}
		}

		workbook.close();
		inputStream.close();
		return result;
	}

	private static final int BATCH_SIZE = 1000;

	@Override
	public String batchUpload(HttpServletRequest request, List<BatchUpload> confirmRequests) {
		CommonProfile profile = AuthUtil.getProfileFromRequest(request);
		Long userId = Long.parseLong(profile.getId());

		TaxonomyBatchUploadThread batchUploadThread = new TaxonomyBatchUploadThread(userId, confirmRequests,
				taxonomyDao, taxonomyRegistryDao, acceptedSynonymDao, taxonomyCache, taxonomyESUpdate,
				taxonomyEventProducer, commonNameSerivce, utilityServiceApi, logActivity,
				request.getHeader(HttpHeaders.AUTHORIZATION));
		Thread thread = new Thread(batchUploadThread, "taxonomy-batch-upload-" + userId);
		thread.start();

		return "Batch upload started for " + confirmRequests.size() + " rows";
	}

	@Override
	public void csvDownload(HttpServletRequest request, Long taxonId, String rankList, String statusList,
			String positionList, String url, String authorId) {
		String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
		userService = headers.addUserHeader(userService, authHeader);
		activityService = headers.addActivityHeader(activityService, authHeader);

		TaxonomyListCSVThread csvThread = new TaxonomyListCSVThread(this, esServicesApi, objectMapper, userService,
				activityService, taxonId, rankList, statusList, positionList, url, authorId);
		Thread thread = new Thread(csvThread);
		thread.start();
	}

	@Override
	public TaxonomyElasticNameListResponse getEsTaxonList(HttpServletRequest request, Long taxonId,
			String rankListString, String statusListString, String positionListString, Integer limit, Long offsetId,
			String offsetPath) {
		return getEsTaxonList(request, taxonId, rankListString, statusListString, positionListString, limit, offsetId,
				offsetPath, true);
	}

	@Override
	public TaxonomyElasticNameListResponse getEsTaxonList(HttpServletRequest request, Long taxonId,
			String rankListString, String statusListString, String positionListString, Integer limit, Long offsetId,
			String offsetPath, boolean includeAggregation) {
		List<TaxonomyListMinimalData> taxonomyListMinimal = new ArrayList<TaxonomyListMinimalData>();
		List<Rank> ranks = rankService.getAllRank(request);
		String offset_tree = null;
		String offsetName = null;
		Long totalCount = (long) 0;
		Map<String, Double> rankValueMapping = new HashMap<>();
		for (Rank rank : ranks) {
			rankValueMapping.put(rank.getName(), rank.getRankValue());
		}

		List<Object> rankList = new ArrayList<>();

		if (rankListString == null || "".equals(rankListString)) {
			rankList = new ArrayList<>(rankService.getAllRankNames());
		} else {
			for (String rank : rankListString.split(",")) {
				rankList.add(rank.toLowerCase().trim());
			}
		}

		List<String> statusList = TaxonomyStatus.getAllOrSpecified(statusListString);

		// verify and construct list of position
		List<String> positionList = TaxonomyPosition.getAllOrSpecified(positionListString);

		List<Object> objectPosition = positionList.stream().map(pos -> (Object) pos).collect(Collectors.toList());

		List<Object> objectStatus = statusList.stream().map(status -> (Object) status).collect(Collectors.toList());

		String treePrefix = null;

		try {
			MapSearchParams pathSearchParams = new MapSearchParams();
			pathSearchParams.setFrom(0);
			pathSearchParams.setLimit(2);
			MapSearchQuery pathSearchQuery = new MapSearchQuery();
			List<MapAndBoolQuery> boolAndLists = new ArrayList<>();
			List<MapExistQuery> andMapExistQueries = new ArrayList<>();
			List<MapOrBoolQuery> boolOrLists = new ArrayList<MapOrBoolQuery>();
			List<MapOrRangeQuery> rangeOrLists = new ArrayList<MapOrRangeQuery>();
			List<MapAndRangeQuery> rangeAndLists = new ArrayList<MapAndRangeQuery>();
			List<MapAndMatchPhraseQuery> andMatchPhraseQueries = new ArrayList<MapAndMatchPhraseQuery>();
			List<MapOrMatchPhraseQuery> orMatchPhraseQueriesnew = new ArrayList<MapOrMatchPhraseQuery>();

			boolAndLists.add(
					assignBoolAndQuery("id", offsetId != null ? List.of(taxonId, offsetId) : List.of(taxonId), null));

			pathSearchQuery.setAndBoolQueries(boolAndLists);
			pathSearchQuery.setOrBoolQueries(boolOrLists);
			pathSearchQuery.setAndRangeQueries(rangeAndLists);
			pathSearchQuery.setOrRangeQueries(rangeOrLists);
			pathSearchQuery.setAndExistQueries(andMapExistQueries);
			pathSearchQuery.setAndMatchPhraseQueries(andMatchPhraseQueries);
			pathSearchQuery.setOrMatchPhraseQueries(orMatchPhraseQueriesnew);
			pathSearchQuery.setSearchParams(pathSearchParams);

			MapResponse result = new MapResponse();
			List<MapDocument> documents = new ArrayList<>();
			List<Object> path = new ArrayList<>();
			result = esServicesApi.search("extended_taxon_definition", "_doc", null, null, false, null, null,
					pathSearchQuery);
			documents = result.getDocuments();
			for (MapDocument document : documents) {
				try {
					SimpleDateFormat df = new SimpleDateFormat(simpleFormatForDate);
					objectMapper.setDateFormat(df);
					TaxonomyListMinimalData acceptedTaxon = objectMapper
							.readValue(String.valueOf(document.getDocument()), TaxonomyListMinimalData.class);
					acceptedTaxon.setRankValue(rankValueMapping.get(acceptedTaxon.getRank()));
					JsonNode rootNode = objectMapper.readTree(String.valueOf(document.getDocument()));
					if (offsetId == null || !acceptedTaxon.getId().equals(offsetId)) {
						path.add(acceptedTaxon.getPath());
						treePrefix = rootNode.has("tree_sort") ? rootNode.get("tree_sort").asText() : null;
					} else if (offsetId != null && acceptedTaxon.getId().equals(offsetId)) {
						offset_tree = rootNode.has("tree_sort") ? rootNode.get("tree_sort").asText() : null;
						offsetPath = rootNode.has("status") ? rootNode.get("status").asText() : null;
						offsetName = rootNode.has("name") ? rootNode.get("name").asText() : null;
					}
				} catch (IOException e) {
					logger.error(e.getMessage());
				}
			}

			MapSearchParams mapSearchParams = new MapSearchParams();
			mapSearchParams.setFrom(0);
			mapSearchParams.setLimit(limit + 1);
			mapSearchParams.setSortOnList(List.of("tree_sort", "status.keyword", "name.raw"));
			mapSearchParams.setSortType(SortTypeEnum.ASC);
			if (offset_tree != null && !"".equalsIgnoreCase(offset_tree)) {
				List<String> searchAfterList = new ArrayList<>();
				if (offset_tree != null)
					searchAfterList.add(offset_tree);
				if (offsetPath != null)
					searchAfterList.add(offsetPath);
				searchAfterList.add(offsetName != null ? offsetName.toLowerCase() : null);

				if (!searchAfterList.isEmpty()) {
					mapSearchParams.setSearchAfterList(searchAfterList);
				}
			}

			MapSearchQuery mapSearchQuery = new MapSearchQuery();
			boolAndLists = new ArrayList<>();
			andMapExistQueries = new ArrayList<>();
			boolOrLists = new ArrayList<MapOrBoolQuery>();
			rangeOrLists = new ArrayList<MapOrRangeQuery>();
			rangeAndLists = new ArrayList<MapAndRangeQuery>();
			andMatchPhraseQueries = new ArrayList<MapAndMatchPhraseQuery>();
			orMatchPhraseQueriesnew = new ArrayList<MapOrMatchPhraseQuery>();

			// status = ACCEPTED
			boolAndLists.add(assignBoolAndQuery("status.keyword", objectStatus, null));
			// boolAndLists.add(assignBoolAndQuery("path.hierarchy", path, null));
			if (!objectPosition.isEmpty()) {
				boolAndLists.add(assignBoolAndQuery("position.keyword", objectPosition, null));
			}
			if (!rankList.isEmpty()) {
				boolAndLists.add(assignBoolAndQuery("rank.keyword", rankList, null));
			}

			mapSearchQuery.setPathHierarchy(path.get(0).toString());
			mapSearchQuery.setTreeSortPrefix(treePrefix);

			mapSearchQuery.setAndBoolQueries(boolAndLists);
			mapSearchQuery.setOrBoolQueries(boolOrLists);
			mapSearchQuery.setAndRangeQueries(rangeAndLists);
			mapSearchQuery.setOrRangeQueries(rangeOrLists);
			mapSearchQuery.setAndExistQueries(andMapExistQueries);
			mapSearchQuery.setAndMatchPhraseQueries(andMatchPhraseQueries);
			mapSearchQuery.setOrMatchPhraseQueries(orMatchPhraseQueriesnew);
			mapSearchQuery.setSearchParams(mapSearchParams);

			result = new MapResponse();
			documents = new ArrayList<>();
			result = esServicesApi.search("extended_taxon_definition", "_doc", null, null, false, null, null,
					mapSearchQuery);
			totalCount = result.getTotalDocuments();
			MapAggregationResponse aggregationResponse = new MapAggregationResponse();
			documents = result.getDocuments();
			if (includeAggregation && offsetId == -1) {
				String omiter = null;

				// filled from three threads at once, so it must be thread-safe: a plain HashMap
				// could drop a result and leave it null below
				Map<String, AggregationResponse> mapAggResponse = new ConcurrentHashMap<String, AggregationResponse>();

				int totalLatch = 3;
				// latch count down
				CountDownLatch latch = new CountDownLatch(totalLatch);

				executor.submit(() -> {
					try {
						AggregationResponse response = esServicesApi.getAggregation("extended_taxon_definition", "_doc",
								"status.keyword", null, null, mapSearchQuery);
						mapAggResponse.put("status.keyword", response);
					} catch (Exception e) {
						logger.error("Aggregation failed for '{}': {}", "status.keyword", e.getMessage(), e);
					} finally {
						latch.countDown();
					}
				});

				executor.submit(() -> {
					try {
						AggregationResponse response = esServicesApi.getAggregation("extended_taxon_definition", "_doc",
								"rank.keyword", null, null, mapSearchQuery);
						mapAggResponse.put("rank.keyword", response);
					} catch (Exception e) {
						logger.error("Aggregation failed for '{}': {}", "rank.keyword", e.getMessage(), e);
					} finally {
						latch.countDown();
					}
				});

				executor.submit(() -> {
					try {
						AggregationResponse response = esServicesApi.getAggregation("extended_taxon_definition", "_doc",
								"position.keyword", null, null, mapSearchQuery);
						mapAggResponse.put("position.keyword", response);
					} catch (Exception e) {
						logger.error("Aggregation failed for '{}': {}", "position.keyword", e.getMessage(), e);
					} finally {
						latch.countDown();
					}
				});

				try {
					if (!latch.await(30, TimeUnit.SECONDS)) { // Timeout after 30s
						logger.warn("Timed out waiting for aggregations");
						// Handle partial results or fail fast
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new RuntimeException("Aggregation interrupted", e);
				}

				// an aggregation that failed or timed out is left out instead of failing the whole list
				AggregationResponse statusAgg = mapAggResponse.get("status.keyword");
				AggregationResponse rankAgg = mapAggResponse.get("rank.keyword");
				AggregationResponse positionAgg = mapAggResponse.get("position.keyword");

				aggregationResponse.setGroupStatus(statusAgg != null ? statusAgg.getGroupAggregation() : null);

				aggregationResponse.setGroupRank(rankAgg != null ? rankAgg.getGroupAggregation() : null);

				aggregationResponse.setGroupPosition(positionAgg != null ? positionAgg.getGroupAggregation() : null);
			}
			for (MapDocument document : documents) {
				try {
					SimpleDateFormat df = new SimpleDateFormat(simpleFormatForDate);
					objectMapper.setDateFormat(df);
					TaxonomyListMinimalData acceptedTaxon = objectMapper
							.readValue(String.valueOf(document.getDocument()), TaxonomyListMinimalData.class);
					acceptedTaxon.setRankValue(rankValueMapping.get(acceptedTaxon.getRank()));
					taxonomyListMinimal.add(acceptedTaxon);
				} catch (IOException e) {
					logger.error(e.getMessage());
				}
			}

			TaxonomyElasticNameListResponse response = new TaxonomyElasticNameListResponse();
			response.setCount(totalCount);
			response.setTaxonomyNameListItems(taxonomyListMinimal);
			response.setAcceptedPath(null);
			response.setSynonymId(null);
			response.setAggregationData(aggregationResponse);
			return response;

		} catch (com.strandls.esmodule.ApiException e) {
			logger.error(e.getMessage());
		}
		return new TaxonomyElasticNameListResponse();
	}

	private MapAndBoolQuery assignBoolAndQuery(String key, List<Object> values, String path) {
		MapAndBoolQuery andBool = new MapAndBoolQuery();
		andBool.setKey(key);
		andBool.setValues(values);
		andBool.setPath(path);
		return andBool;

	}

	/** Only for the migration purpose */
	@Override
	public Map<String, TaxonomyDefinition> updateItalicisedForm() {

		Map<String, TaxonomyDefinition> result = new HashMap<>();
		String queryString = "from TaxonomyDefinition td order by id";
		Map<String, Object> param = new HashMap<>();

		Long rowCount = taxonomyDao.getRowCount();

		int i = 0;
		while (i < rowCount) {
			int offset = i;
			int limit = BATCH_SIZE;
			limit = offset + limit > rowCount.intValue() ? rowCount.intValue() : limit;
			List<TaxonomyDefinition> definitions = taxonomyDao.getByQueryString(queryString, param, limit, offset);

			for (TaxonomyDefinition taxonomyDefinition : definitions) {
				try {
					ParsedName parsedName = utilityServiceApi.getNameParsed(taxonomyDefinition.getName());
					String italicisedForm = TaxonomyUtil.getItalicisedForm(parsedName, taxonomyDefinition.getRank());
					taxonomyDefinition.setItalicisedForm(italicisedForm);
					update(taxonomyDefinition);
				} catch (ApiException e) {
					result.put(taxonomyDefinition.getName(), taxonomyDefinition);
				}
			}

			i += BATCH_SIZE;
		}

		return result;
	}
}
