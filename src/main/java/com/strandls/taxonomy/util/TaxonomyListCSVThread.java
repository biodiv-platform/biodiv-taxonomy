package com.strandls.taxonomy.util;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opencsv.CSVWriter;
import com.strandls.activity.controller.ActivityServiceApi;
import com.strandls.esmodule.controllers.EsServicesApi;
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
import com.strandls.taxonomy.pojo.TaxonomyESDocument;
import com.strandls.taxonomy.pojo.response.TaxonomyElasticNameListResponse;
import com.strandls.taxonomy.service.TaxonomyDefinitionSerivce;
import com.strandls.user.ApiException;
import com.strandls.user.controller.UserServiceApi;
import com.strandls.user.pojo.DownloadLogData;

/**
 * Builds the taxonomy list page CSV in the background, the same way the
 * species list page CSV is built (SpeciesListCSVThread in biodiv-species):
 * pages through the same ES list the page shows, writes every row to
 * /app/data/biodiv/data-archive/listpagecsv, mails the user and logs the
 * download.
 */
public class TaxonomyListCSVThread implements Runnable {

	private static final Logger logger = LoggerFactory.getLogger(TaxonomyListCSVThread.class);

	private static final String BASE_PATH = "/app/data/biodiv";
	private static final String MODULE_PATH = "/data-archive/listpagecsv";
	private static final String ES_INDEX = "extended_taxon_definition";
	private static final String ES_TYPE = "_doc";
	private static final int PAGE_SIZE = 1000;

	private static final String[] CSV_HEADERS = { "Taxon ID", "Name", "Canonical Form", "Italicised Form", "Rank",
			"Status", "Position", "Species Group", "Accepted IDs", "Accepted Names", "Common Names", "Hierarchy",
			"Path" };

	private final TaxonomyDefinitionSerivce taxonomyService;
	private final EsServicesApi esServicesApi;
	private final ObjectMapper objectMapper;
	private final UserServiceApi userService;
	private final ActivityServiceApi activityService;

	private final Long taxonId;
	private final String rankList;
	private final String statusList;
	private final String positionList;
	private final String url;
	private final String authorId;

	public TaxonomyListCSVThread(TaxonomyDefinitionSerivce taxonomyService, EsServicesApi esServicesApi,
			ObjectMapper objectMapper, UserServiceApi userService, ActivityServiceApi activityService, Long taxonId,
			String rankList, String statusList, String positionList, String url, String authorId) {
		this.taxonomyService = taxonomyService;
		this.esServicesApi = esServicesApi;
		this.objectMapper = objectMapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
		this.userService = userService;
		this.activityService = activityService;
		this.taxonId = taxonId;
		this.rankList = rankList;
		this.statusList = statusList;
		this.positionList = positionList;
		this.url = url;
		this.authorId = authorId;
	}

	@Override
	public void run() {
		DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss");
		logger.info("Taxonomy List Download Request Received : RequestId = {} {}", authorId,
				dtf.format(LocalDateTime.now()));

		String fileName = "taxonomy_" + System.currentTimeMillis() + ".csv";
		String filePath = BASE_PATH + MODULE_PATH + File.separator + fileName;
		String fileGenerationStatus = "FAILED";
		String fileType = "CSV";

		try (CSVWriter writer = new CSVWriter(new FileWriter(filePath))) {
			writer.writeNext(CSV_HEADERS);

			Set<Long> seen = new LinkedHashSet<>();
			Long offsetId = -1L;
			String offsetPath = "";

			while (true) {
				// The request is only used to fetch ranks, which needs no user context.
				// Filter counts are skipped: the CSV does not use them.
				TaxonomyElasticNameListResponse page = taxonomyService.getEsTaxonList(null, taxonId, rankList,
						statusList, positionList, PAGE_SIZE, offsetId, offsetPath, false);

				List<TaxonomyListMinimalData> items = page == null ? null : page.getTaxonomyNameListItems();
				if (items == null || items.isEmpty())
					break;

				List<TaxonomyListMinimalData> newItems = new ArrayList<>();
				for (TaxonomyListMinimalData item : items) {
					if (item.getId() != null && seen.add(item.getId()))
						newItems.add(item);
				}

				writeRows(writer, newItems);

				Long lastId = items.get(items.size() - 1).getId();
				logger.info("Taxonomy List Download RequestId = {} rows written = {}", authorId, seen.size());

				// stop on the last page, or if a page brought nothing new
				if (items.size() < PAGE_SIZE || newItems.isEmpty())
					break;

				offsetId = lastId;
				offsetPath = page.getAcceptedPath();
			}

			writer.flush();
			fileGenerationStatus = "SUCCESS";
			logger.info("Taxonomy list file generated successfully @ {}", filePath);
		} catch (Exception e) {
			logger.error("Taxonomy list file generation failed @ {} due to - {}", filePath, e.getMessage(), e);
		}

		if ("SUCCESS".equals(fileGenerationStatus)) {
			try {
				activityService.speciesDownloadMail(fileName, "taxonomy");
			} catch (Exception e) {
				logger.error("Taxonomy download mail failed: {}", e.getMessage());
			}

			DownloadLogData data = new DownloadLogData();
			data.setFilePath(MODULE_PATH + File.separator + fileName);
			data.setFileType(fileType);
			data.setFilterUrl(url);
			data.setStatus(fileGenerationStatus);
			data.setNotes("Taxonomy List");
			data.setSourcetype("Taxonomy");
			try {
				userService.logDocumentDownload(data);
			} catch (ApiException e) {
				logger.error(e.getMessage());
			}
		} else {
			try {
				Files.deleteIfExists(Paths.get(filePath));
			} catch (IOException e) {
				logger.error(e.getMessage());
			}
		}
	}

	/**
	 * Writes one row per taxon. The list page only carries minimal data, so the
	 * full ES documents of the page are fetched in one call for the extra
	 * columns; a taxon missing there falls back to its minimal data.
	 */
	private void writeRows(CSVWriter writer, List<TaxonomyListMinimalData> items) {
		if (items.isEmpty())
			return;

		Map<Long, TaxonomyESDocument> fullDocs = fetchFullDocuments(
				items.stream().map(TaxonomyListMinimalData::getId).collect(Collectors.toList()));

		for (TaxonomyListMinimalData item : items) {
			TaxonomyESDocument doc = fullDocs.get(item.getId());
			String[] row;
			if (doc != null) {
				row = new String[] { str(doc.getId()), str(doc.getName()), str(doc.getCanonical_form()),
						str(doc.getItalicised_form()), str(doc.getRank()), str(doc.getStatus()), str(doc.getPosition()), str(doc.getGroup_name()),
						joinLongs(doc.getAccepted_ids()), join(doc.getAccepted_names()),
						joinNodeNames(doc.getCommon_names(), "name", ", "), joinNodeNames(doc.getHierarchy(), "taxon_name", " > "),
						str(doc.getPath()) };
			} else {
				row = new String[] { str(item.getId()), str(item.getName()), "", "", str(item.getRank()),
						str(item.getStatus()), str(item.getPosition()), "", joinLongs(item.getAcceptedIds()), "", "",
						"", str(item.getPath()) };
			}
			writer.writeNext(row);
		}
	}

	private Map<Long, TaxonomyESDocument> fetchFullDocuments(List<Long> ids) {
		Map<Long, TaxonomyESDocument> docs = new HashMap<>();
		try {
			MapSearchParams params = new MapSearchParams();
			params.setFrom(0);
			params.setLimit(ids.size());

			MapAndBoolQuery idQuery = new MapAndBoolQuery();
			idQuery.setKey("id");
			idQuery.setValues(new ArrayList<Object>(ids));

			MapSearchQuery query = new MapSearchQuery();
			List<MapAndBoolQuery> andBool = new ArrayList<>();
			andBool.add(idQuery);
			query.setAndBoolQueries(andBool);
			query.setOrBoolQueries(new ArrayList<MapOrBoolQuery>());
			query.setAndRangeQueries(new ArrayList<MapAndRangeQuery>());
			query.setOrRangeQueries(new ArrayList<MapOrRangeQuery>());
			query.setAndExistQueries(new ArrayList<MapExistQuery>());
			query.setAndMatchPhraseQueries(new ArrayList<MapAndMatchPhraseQuery>());
			query.setOrMatchPhraseQueries(new ArrayList<MapOrMatchPhraseQuery>());
			query.setSearchParams(params);

			MapResponse response = esServicesApi.search(ES_INDEX, ES_TYPE, null, null, false, null, null, query);
			if (response == null || response.getDocuments() == null)
				return docs;

			for (MapDocument document : response.getDocuments()) {
				try {
					TaxonomyESDocument doc = objectMapper.readValue(String.valueOf(document.getDocument()),
							TaxonomyESDocument.class);
					if (doc.getId() != null)
						docs.put(doc.getId(), doc);
				} catch (Exception e) {
					logger.error(e.getMessage());
				}
			}
		} catch (Exception e) {
			logger.error("Fetching full taxonomy documents failed: {}", e.getMessage());
		}
		return docs;
	}

	private static String str(Object value) {
		return value == null ? "" : String.valueOf(value);
	}

	private static String join(List<String> values) {
		if (values == null)
			return "";
		return values.stream().filter(v -> v != null && !v.isEmpty()).collect(Collectors.joining(", "));
	}

	private static String joinLongs(List<Long> values) {
		if (values == null)
			return "";
		return values.stream().filter(v -> v != null).map(String::valueOf).collect(Collectors.joining(", "));
	}

	/**
	 * Takes one field from each JSON node. Their shape comes from
	 * extendedTaxonDefinition.sql: hierarchy entries are {taxon_id, taxon_rank,
	 * taxon_name}, common names are {id, name, language_id, language_name,
	 * three_letter_code}.
	 */
	private static String joinNodeNames(List<JsonNode> nodes, String field, String separator) {
		if (nodes == null)
			return "";
		List<String> names = new ArrayList<>();
		for (JsonNode node : nodes) {
			if (node == null || node.isNull())
				continue;
			if (node.has(field) && !node.get(field).isNull())
				names.add(node.get(field).asText());
			else if (node.isValueNode())
				names.add(node.asText());
		}
		return String.join(separator, names);
	}
}
