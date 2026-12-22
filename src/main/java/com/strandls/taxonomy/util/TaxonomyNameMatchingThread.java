package com.strandls.taxonomy.util;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.strandls.esmodule.controllers.EsServicesApi;
import com.strandls.esmodule.pojo.TaxonMatchQuery;
import com.strandls.utility.controller.UtilityServiceApi;
import com.strandls.utility.pojo.ParsedName;

public class TaxonomyNameMatchingThread implements Runnable {

	private byte[] fileBytes;
	private String uploadedFileName;
	private Integer index;
	private Integer synonym;
	private Integer cname;
	private String rank;
	private EsServicesApi esServicesApi;
	private UtilityServiceApi utilityServiceApi;
	private String basePath;
	private String modulePath;
	private Long userId;

	private volatile File outputFile;

	private static final int NAME_MATCH_BATCH_SIZE = 1000;
	private static final int NAME_PARSE_BATCH_SIZE = 1000;
	private static final String SYNONYM_STATUS = "SYNONYM";

	private static final int MAX_CELL_LENGTH = 32767;

	/** Column of the uploaded sheet that holds the rank of the given name. */
	private static final Set<String> RANK_HEADERS = Set.of("rank", "taxon rank", "taxonrank");
	private static final Set<String> RANKS = Set.of("kingdom", "phylum", "class", "order", "superfamily", "family",
			"subfamily", "tribe", "genus", "subgenus", "species", "infraspecies");
	private static final Set<String> INFRASPECIFIC_RANKS = Set.of("subspecies", "variety", "form");

	private static final String MATCH_SEPARATOR = " | ";
	private static final String MISSING = "-";

	public static final String META_SHEET = "name_matching_meta";
	public static final String META_VERSION = "version";
	public static final String META_INDEX = "index";
	public static final String META_SYNONYM = "synonym";
	public static final String META_CNAME = "cname";
	public static final String META_RANK = "rank";
	public static final String META_RESULT_COLUMNS = "resultColumns";
	public static final String META_VERSION_VALUE = "1";

	public static final String DETAILS_SHEET = "name_matching_details";
	public static final String DETAIL_SYNONYM = "synonym";
	public static final String DETAIL_RANK = "rank";
	private static final int DETAIL_CHUNK = 30000;
	private static final ObjectMapper JSON = new ObjectMapper();

	private Sheet detailsSheet;
	private int detailsRowNum;

	private int colOffset = 0;

	private static final String[] MAIN_RESULT_COLUMNS = { "Match Status", "Match Count", "Matched Name", "Matched Rank",
			"Matched Status", "Position", "Group", "Hierarchy", "Taxon Id", "Accepted Id", "Species Id",
			"Accepted Names" };

	private final Logger logger = LoggerFactory.getLogger(TaxonomyNameMatchingThread.class);

	private Map<String, ParsedName> parsedNames = new HashMap<>();
	private Map<String, List<Object>> matchResults = new HashMap<>();
	private Map<Long, Long> speciesIds = new HashMap<>();
	private Map<Integer, String> rankMap = new HashMap<>();
	private int givenRankCol = -1;

	public TaxonomyNameMatchingThread(FormDataBodyPart filePart, Integer index, Integer synonym, Integer cname,
			String rank, EsServicesApi esServicesApi, UtilityServiceApi utilityServiceApi) {
		this(filePart, index, synonym, cname, rank, esServicesApi, utilityServiceApi, null, null);
	}

	public TaxonomyNameMatchingThread(FormDataBodyPart filePart, Integer index, Integer synonym, Integer cname,
			String rank, EsServicesApi esServicesApi, UtilityServiceApi utilityServiceApi, String basePath,
			String modulePath) {
		this(filePart, index, synonym, cname, rank, esServicesApi, utilityServiceApi, basePath, modulePath, null);
	}

	public TaxonomyNameMatchingThread(FormDataBodyPart filePart, Integer index, Integer synonym, Integer cname,
			String rank, EsServicesApi esServicesApi, UtilityServiceApi utilityServiceApi, String basePath,
			String modulePath, Long userId) {
		super();
		this.userId = userId;
		try (InputStream in = filePart.getValueAs(InputStream.class)) {
			this.fileBytes = in.readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException("Could not read uploaded file", e);
		}
		try {
			if (filePart.getContentDisposition() != null) {
				this.uploadedFileName = filePart.getContentDisposition().getFileName();
			}
		} catch (Exception e) {
			logger.debug("Could not read uploaded file name: {}", e.getMessage());
		}
		this.index = index;
		this.synonym = synonym;
		this.cname = cname;
		this.rank = rank;
		this.esServicesApi = esServicesApi;
		this.utilityServiceApi = utilityServiceApi;
		this.basePath = basePath;
		this.modulePath = modulePath;
	}

	public File getOutputFile() {
		return outputFile;
	}

	@Override
	public void run() {

		try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(fileBytes))) {
			Sheet sheet = workbook.getSheetAt(0);

			if (rank != null && !rank.isBlank()) {
				for (String ranki : rank.split("\\|")) {
					String[] rankDet = ranki.split("\\s*:\\s*");
					rankMap.put(Integer.valueOf(rankDet[1].trim()), rankDet[0].trim());
				}
			}

			Row headersRow = sheet.getRow(0);
			if (headersRow == null) {
				logger.error("Uploaded sheet has no header row; nothing to match");
				return;
			}
			for (Cell header : headersRow) {
				if (givenRankCol == -1 && RANK_HEADERS.contains(header.toString().trim().toLowerCase())) {
					givenRankCol = header.getColumnIndex();
				}
			}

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
			parsedNames = bulkParseNames(namesToParse);

			Map<String, TaxonMatchQuery> matchQueries = new LinkedHashMap<>();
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
				if (givenRank(row) != null) {
					// Used when the exact name only exists at another rank
					addMatchQuery(matchQueries, null, canonicalOf(parsedNames, cellText));
				}

				// Hierarchy columns: by canonical name only, the rank is checked on the results
				for (Integer hierIndex : rankMap.keySet()) {
					Cell hiercell = row.getCell(hierIndex);
					if (hiercell != null) {
						addMatchQuery(matchQueries, null, canonicalOf(parsedNames, hiercell.toString()));
					}
				}
			}
			matchResults = bulkMatchNames(matchQueries);

			Set<Long> matchedTaxonIds = new LinkedHashSet<>();
			for (List<Object> matchList : matchResults.values()) {
				for (Object match : matchList) {
					Long id = taxonIdOf(match);
					if (id != null) {
						matchedTaxonIds.add(id);
					}
				}
			}
			speciesIds = fetchSpeciesIds(new ArrayList<>(matchedTaxonIds));

			List<Integer> rankCols = new ArrayList<>(new TreeSet<>(rankMap.keySet()));
			List<String> resultHeaders = buildResultHeaders(rankCols);
			shiftOriginalColumns(sheet, resultHeaders.size());
			writeResultHeaders(workbook, sheet.getRow(0), resultHeaders);
			startDetailsSheet(workbook);

			for (Row row : sheet) {
				if (row.getRowNum() == 0) {
					continue;
				}
				try {
					writeRowResults(row, 0, rankCols);
				} catch (Exception e) {
					logger.error("Failed to write match results for row {}: {}", row.getRowNum(), e.getMessage(), e);
				}
			}
			writeMetadata(workbook, resultHeaders.size());
			workbook.setSheetHidden(workbook.getSheetIndex(detailsSheet), true);

			File out = resolveOutputFile();
			try (FileOutputStream fos = new FileOutputStream(out)) {
				workbook.write(fos);
			}
			outputFile = out;
			logger.info("Name matching results written to {}", out.getAbsolutePath());

		} catch (Exception e) {
			logger.error("Name matching failed: {}", e.getMessage(), e);
		} finally {
			fileBytes = null;
		}
	}

	private void shiftOriginalColumns(Sheet sheet, int count) {
		int lastCol = -1;
		for (Row row : sheet) {
			lastCol = Math.max(lastCol, row.getLastCellNum() - 1);
		}
		if (lastCol >= 0) {
			int[] widths = new int[lastCol + 1];
			for (int c = 0; c <= lastCol; c++) {
				widths[c] = sheet.getColumnWidth(c);
			}
			sheet.shiftColumns(0, lastCol, count);
			for (int c = 0; c <= lastCol; c++) {
				sheet.setColumnWidth(c + count, widths[c]);
			}
		}
		for (int c = 0; c < count; c++) {
			sheet.setColumnWidth(c, 20 * 256);
		}
		colOffset = count;
	}

	private Cell origCell(Row row, int originalCol) {
		return row.getCell(originalCol + colOffset);
	}

	/**
	 * Rank given for the name in this row, or null when the sheet has no rank column
	 * or the value isn't a rank we know (then names of every rank are matched).
	 */
	private String givenRank(Row row) {
		Cell cell = givenRankCol == -1 ? null : origCell(row, givenRankCol);
		String value = cell == null ? "" : cell.toString().trim().toLowerCase();
		if (INFRASPECIFIC_RANKS.contains(value)) {
			return "infraspecies";
		}
		return RANKS.contains(value) ? value : null;
	}

	/** The matches of the given rank; all of them when no rank is given. */
	private static List<Object> ofRank(List<Object> matches, String rank) {
		if (rank == null) {
			return matches;
		}
		return matches.stream().filter(m -> rank.equalsIgnoreCase(fmt(((Map<?, ?>) m).get("rank")).trim())).toList();
	}

	private void startDetailsSheet(Workbook workbook) {
		int existing = workbook.getSheetIndex(DETAILS_SHEET);
		if (existing >= 0) {
			workbook.removeSheetAt(existing);
		}
		detailsSheet = workbook.createSheet(DETAILS_SHEET);
		Row header = detailsSheet.createRow(0);
		header.createCell(0).setCellValue("row");
		header.createCell(1).setCellValue("kind");
		header.createCell(2).setCellValue("name");
		header.createCell(3).setCellValue("matches (JSON, may continue in next columns)");
		detailsRowNum = 1;
	}

	private void addDetail(int dataRowNum, String kind, String name, List<Object> matches) {
		try {
			List<Map<String, Object>> slim = new ArrayList<>();
			for (Object match : matches) {
				Map<?, ?> m = (Map<?, ?>) match;
				Long id = taxonIdOf(match);
				Map<String, Object> s = new LinkedHashMap<>();
				s.put("name", m.get("name"));
				s.put("rank", m.get("rank"));
				s.put("status", m.get("status"));
				s.put("position", m.get("position"));
				s.put("group_name", m.get("group_name"));
				s.put("hierarchy", m.get("hierarchy"));
				s.put("id", id);
				s.put("acceptedId", m.get("accepted_ids"));
				s.put("speciesId", id == null ? null : speciesIds.get(id));
				// Given names and synonyms only, not rank columns
				if (DETAIL_SYNONYM.equals(kind)) {
					s.put("acceptedNames", acceptedNamesOf(match));
				}
				slim.add(s);
			}
			String json = JSON.writeValueAsString(slim);

			Row r = detailsSheet.createRow(detailsRowNum++);
			r.createCell(0).setCellValue(String.valueOf(dataRowNum));
			r.createCell(1).setCellValue(kind);
			r.createCell(2).setCellValue(name);
			int col = 3;
			for (int start = 0; start < json.length(); start += DETAIL_CHUNK) {
				r.createCell(col++).setCellValue(json.substring(start, Math.min(start + DETAIL_CHUNK, json.length())));
			}
		} catch (Exception e) {
			logger.warn("Could not save {} details for '{}' in row {}: {}", kind, name, dataRowNum, e.getMessage());
		}
	}

	private void writeMetadata(Workbook workbook, int resultColumnCount) {
		int existing = workbook.getSheetIndex(META_SHEET);
		if (existing >= 0) {
			workbook.removeSheetAt(existing);
		}
		Sheet meta = workbook.createSheet(META_SHEET);
		String[][] entries = { { META_VERSION, META_VERSION_VALUE }, { META_INDEX, String.valueOf(index) },
				{ META_SYNONYM, String.valueOf(synonym) }, { META_CNAME, String.valueOf(cname) },
				{ META_RANK, rank == null ? "" : rank }, { META_RESULT_COLUMNS, String.valueOf(resultColumnCount) } };
		for (int i = 0; i < entries.length; i++) {
			Row r = meta.createRow(i);
			r.createCell(0).setCellValue(entries[i][0]);
			r.createCell(1).setCellValue(entries[i][1]);
		}
		workbook.setSheetHidden(workbook.getSheetIndex(meta), true);
	}

	private List<String> buildResultHeaders(List<Integer> rankCols) {
		List<String> resultHeaders = new ArrayList<>(List.of(MAIN_RESULT_COLUMNS));
		if (synonym != -1) {
			resultHeaders.add("Synonym Matches");
		}
		if (cname != -1) {
			resultHeaders.add("Common Name Matches");
			resultHeaders.add("Unmatched Common Names");
		}
		for (Integer hierIndex : rankCols) {
			resultHeaders.add(rankMap.get(hierIndex) + " Match");
		}
		return resultHeaders;
	}

	private void writeResultHeaders(Workbook workbook, Row headersRow, List<String> resultHeaders) {
		CellStyle headerStyle = workbook.createCellStyle();
		Font bold = workbook.createFont();
		bold.setBold(true);
		headerStyle.setFont(bold);

		int col = 0;
		for (String header : resultHeaders) {
			Cell c = headersRow.createCell(col++);
			c.setCellValue(header);
			c.setCellStyle(headerStyle);
		}
	}

	private void writeRowResults(Row row, int startCol, List<Integer> rankCols) {
		int col = startCol;
		Cell cell = origCell(row, index);
		String cellText = cell == null ? "" : cell.toString();

		// ---- Main name ----
		List<Object> matches = new ArrayList<>();
		String status;
		if (cellText.isBlank()) {
			status = "No name";
		} else {
			String canonical = canonicalOf(parsedNames, cellText);
			if (canonical == null) {
				status = "Could not parse";
			} else {
				String givenRank = givenRank(row);
				matches = ofRank(lookupMatches(matchResults, cellText, canonical), givenRank);
				if (matches.isEmpty() && givenRank != null) {
					matches = ofRank(lookupMatches(matchResults, null, canonical), givenRank);
				}
				if (matches.isEmpty()) {
					status = "No match";
				} else if (matches.size() == 1) {
					status = "Single match";
				} else {
					status = "Multiple matches";
				}
			}
		}

		setText(row, col++, status);
		row.createCell(col++).setCellValue(matches.size());
		setText(row, col++, joinField(matches, "name"));
		setText(row, col++, joinField(matches, "rank"));
		setText(row, col++, joinField(matches, "status"));
		setText(row, col++, joinField(matches, "position"));
		setText(row, col++, joinField(matches, "group_name"));

		List<String> hierarchies = new ArrayList<>();
		List<String> ids = new ArrayList<>();
		List<String> sids = new ArrayList<>();
		for (Object match : matches) {
			String h = formatHierarchy(((Map<?, ?>) match).get("hierarchy"));
			hierarchies.add(h.isEmpty() ? MISSING : h);
			Long id = taxonIdOf(match);
			ids.add(id == null ? MISSING : id.toString());
			Long sid = id == null ? null : speciesIds.get(id);
			sids.add(sid == null ? MISSING : sid.toString());
		}
		setText(row, col++, String.join(MATCH_SEPARATOR, hierarchies));
		setText(row, col++, String.join(MATCH_SEPARATOR, ids));
		setText(row, col++, joinField(matches, "accepted_ids"));
		setText(row, col++, String.join(MATCH_SEPARATOR, sids));

		List<String> accepted = new ArrayList<>();
		for (Object match : matches) {
			String a = formatAcceptedNames(acceptedNamesOf(match));
			accepted.add(a.isEmpty() ? MISSING : a);
		}
		setText(row, col++, String.join(MATCH_SEPARATOR, accepted));

		// ---- Synonyms ----
		if (synonym != -1) {
			List<String> parts = new ArrayList<>();
			Cell synCell = origCell(row, synonym);
			if (synCell != null && !cellText.isBlank()) {
				for (String syn : synCell.toString().split("\\s*\\|\\s*")) {
					if (syn.isBlank()) {
						continue;
					}
					String canonical = canonicalOf(parsedNames, syn);
					if (canonical == null) {
						parts.add(syn + " => could not parse");
						continue;
					}
					List<Object> synMatches = lookupMatches(matchResults, cellText, canonical);
					parts.add(syn + " => " + (synMatches.isEmpty() ? "no match" : describeMatches(synMatches)));
					if (!synMatches.isEmpty()) {
						addDetail(row.getRowNum(), DETAIL_SYNONYM, syn, synMatches);
					}
				}
			}
			setText(row, col++, String.join(MATCH_SEPARATOR, parts));
		}

		// ---- Common names (checked against the main name's matches) ----
		if (cname != -1) {
			List<String> matched = new ArrayList<>();
			List<String> unmatched = new ArrayList<>();
			Cell cnCell = origCell(row, cname);
			if (cnCell != null) {
				Map<String, Set<Long>> cnameIndex = buildCommonNameIndex(matches);
				for (String[] langAndName : parseCommonNames(cnCell.toString(), row.getRowNum())) {
					String lang = langAndName[0];
					String name = langAndName[1];
					Set<Long> cnIds = cnameIndex.get(name + "#" + lang);
					if (cnIds != null) {
						matched.add(lang + ": " + name + " (id=" + joinLongs(cnIds) + ")");
					} else {
						unmatched.add(lang + ": " + name);
					}
				}
			}
			setText(row, col++, String.join(MATCH_SEPARATOR, matched));
			setText(row, col++, String.join(MATCH_SEPARATOR, unmatched));
		}

		// ---- Rank / hierarchy columns ----
		for (Integer hierIndex : rankCols) {
			Cell hierCell = origCell(row, hierIndex);
			String value = "";
			if (hierCell != null && !hierCell.toString().isBlank()) {
				String canonical = canonicalOf(parsedNames, hierCell.toString());
				if (canonical == null) {
					value = "Could not parse";
				} else {
					List<Object> hierMatches = ofRank(lookupMatches(matchResults, null, canonical),
							rankMap.get(hierIndex));
					value = hierMatches.isEmpty() ? "No match" : describeMatches(hierMatches);
					if (!hierMatches.isEmpty()) {
						addDetail(row.getRowNum(), DETAIL_RANK, rankMap.get(hierIndex), hierMatches);
					}
				}
			}
			setText(row, col++, value);
		}
	}

	private Map<String, Set<Long>> buildCommonNameIndex(List<Object> matches) {
		Map<String, Set<Long>> index = new HashMap<>();
		for (Object match : matches) {
			Object cnames = ((Map<?, ?>) match).get("common_names");
			if (!(cnames instanceof Collection)) {
				continue;
			}
			for (Object nameEntry : (Collection<?>) cnames) {
				if (!(nameEntry instanceof Map)) {
					continue;
				}
				Map<?, ?> nameMap = (Map<?, ?>) nameEntry;
				Object idObj = nameMap.get("id");
				Object nameObj = nameMap.get("name");
				Object langObj = nameMap.get("language_name");
				if (!(idObj instanceof Number) || nameObj == null || langObj == null) {
					logger.warn("Skipping common_names entry with missing field(s): {}", nameMap);
					continue;
				}
				String key = nameObj.toString().trim() + "#" + langObj.toString().trim();
				index.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(((Number) idObj).longValue());
			}
		}
		return index;
	}

	private List<String[]> parseCommonNames(String cellText, int rowNum) {
		List<String[]> result = new ArrayList<>();
		for (String langGroup : cellText.split("\\s*\\|\\s*")) {
			if (langGroup.trim().isEmpty()) {
				continue;
			}
			String[] cnamedet = langGroup.split("\\s*:\\s*", 2);
			if (cnamedet.length < 2) {
				logger.warn("Skipping malformed common name entry '{}' in cell for row {}", langGroup, rowNum);
				continue;
			}
			String lang = cnamedet[0].trim();
			for (String rawName : cnamedet[1].split("\\s*,\\s*")) {
				String name = rawName.trim();
				if (!name.isEmpty()) {
					result.add(new String[] { lang, name });
				}
			}
		}
		return result;
	}

	private String describeMatches(List<Object> matches) {
		List<String> parts = new ArrayList<>();
		for (Object match : matches) {
			Map<?, ?> m = (Map<?, ?>) match;
			Long id = taxonIdOf(match);
			Long sid = id == null ? null : speciesIds.get(id);
			StringBuilder sb = new StringBuilder();
			sb.append(fmt(m.get("name"))).append(" (").append(fmt(m.get("rank"))).append(", ")
					.append(fmt(m.get("status"))).append(", id=").append(id == null ? MISSING : id);
			if (sid != null) {
				sb.append(", speciesId=").append(sid);
			}
			sb.append(")");
			parts.add(sb.toString());
		}
		return String.join("; ", parts);
	}

	private static String joinField(List<Object> matches, String key) {
		List<String> parts = new ArrayList<>();
		for (Object match : matches) {
			String v = fmt(((Map<?, ?>) match).get(key));
			parts.add(v.isEmpty() ? MISSING : v);
		}
		return String.join(MATCH_SEPARATOR, parts);
	}

	private static String fmt(Object value) {
		if (value == null) {
			return "";
		}
		if (value instanceof Collection) {
			List<String> parts = new ArrayList<>();
			for (Object o : (Collection<?>) value) {
				parts.add(fmt(o));
			}
			return String.join(",", parts);
		}
		return value.toString();
	}

	private static String formatHierarchy(Object hierarchy) {
		if (!(hierarchy instanceof Collection)) {
			return fmt(hierarchy);
		}
		List<String> parts = new ArrayList<>();
		for (Object node : (Collection<?>) hierarchy) {
			if (node instanceof Map) {
				Map<?, ?> m = (Map<?, ?>) node;
				Object name = m.get("taxon_name");
				if (name == null) {
					name = m.get("normalized_name");
				}
				if (name == null) {
					name = m.get("name");
				}
				if (name == null) {
					parts.add(m.toString());
					continue;
				}
				Object nodeRank = m.get("taxon_rank");
				Object nodeId = m.get("taxon_id");
				parts.add(name + " [" + fmt(nodeRank) + ", id=" + (nodeId == null ? MISSING : nodeId) + "]");
			} else if (node != null) {
				parts.add(node.toString());
			}
		}
		return String.join(" > ", parts);
	}

	private static String joinLongs(Collection<Long> values) {
		List<String> parts = new ArrayList<>();
		for (Long v : values) {
			parts.add(v.toString());
		}
		return String.join(",", parts);
	}

	private static List<Map<String, Object>> acceptedNamesOf(Object match) {
		Map<?, ?> m = (Map<?, ?>) match;
		if (!SYNONYM_STATUS.equalsIgnoreCase(fmt(m.get("status")))) {
			return null;
		}
		List<?> ids = asList(m.get("accepted_ids"));
		List<?> names = asList(m.get("accepted_names"));
		List<Map<String, Object>> result = new ArrayList<>();
		for (int i = 0; i < Math.max(ids.size(), names.size()); i++) {
			Long id = i < ids.size() ? toLong(ids.get(i)) : null;
			String name = i < names.size() && names.get(i) != null ? names.get(i).toString().trim() : null;
			if (id == null && (name == null || name.isEmpty())) {
				continue;
			}
			Map<String, Object> taxon = new LinkedHashMap<>();
			taxon.put("id", id);
			taxon.put("name", name == null || name.isEmpty() ? null : name);
			result.add(taxon);
		}
		return result.isEmpty() ? null : result;
	}

	private static List<?> asList(Object value) {
		if (value instanceof List) {
			return (List<?>) value;
		}
		return value == null ? new ArrayList<>() : List.of(value);
	}

	private static Long toLong(Object value) {
		if (value instanceof Number) {
			return ((Number) value).longValue();
		}
		try {
			return value == null ? null : Long.valueOf(value.toString().trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String formatAcceptedNames(List<Map<String, Object>> taxa) {
		if (taxa == null || taxa.isEmpty()) {
			return "";
		}
		List<String> parts = new ArrayList<>();
		for (Map<String, Object> t : taxa) {
			String name = fmt(t.get("name"));
			Object id = t.get("id");
			parts.add((name.isEmpty() ? MISSING : name) + " [id=" + (id == null ? MISSING : id) + "]");
		}
		return String.join("; ", parts);
	}

	private static Long taxonIdOf(Object match) {
		Object idObj = ((Map<?, ?>) match).get("id");
		return idObj instanceof Number ? ((Number) idObj).longValue() : null;
	}

	private static void setText(Row row, int col, String value) {
		String v = value == null ? "" : value;
		if (v.length() > MAX_CELL_LENGTH) {
			v = v.substring(0, MAX_CELL_LENGTH - 3) + "...";
		}
		row.createCell(col).setCellValue(v);
	}

	private File resolveOutputFile() throws IOException {
		String fileName = buildFileName();
		if (basePath == null || basePath.isBlank()) {
			return new File(System.getProperty("java.io.tmpdir"), fileName);
		}
		String modulePathForDownloads = modulePath == null ? "" : modulePath;
		String filePath = basePath + modulePathForDownloads + File.separator + fileName;
		File out = new File(filePath);
		File dir = out.getParentFile();
		if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
			throw new IOException("Could not create folder " + dir.getAbsolutePath());
		}
		return out;
	}

	private String buildFileName() {
		String base = "name_matching";
		if (uploadedFileName != null && !uploadedFileName.isBlank()) {
			base = uploadedFileName.replaceFirst("\\.[^.]+$", "");
		}
		base = base.replaceAll("[^A-Za-z0-9._-]", "_");
		String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"));
		String userPrefix = userId != null ? userId + "_" : "";
		return userPrefix + base + "_matched_" + timestamp + ".xlsx";
	}

	// ------------------------------------------------------------------------
	// Bulk lookups
	// ------------------------------------------------------------------------

	private static String matchKey(String scientificText, String canonicalText) {
		return scientificText + "\u0000" + canonicalText;
	}

	private static String canonicalOf(Map<String, ParsedName> parsedNames, String name) {
		ParsedName p = parsedNames.get(name);
		if (p == null || p.getCanonical() == null) {
			return null;
		}
		String simple = p.getCanonical().getSimple();
		return (simple == null || simple.isBlank()) ? null : simple;
	}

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

	private Map<String, List<Object>> bulkMatchNames(Map<String, TaxonMatchQuery> queries) {
		Map<String, List<Object>> results = new HashMap<>();
		List<TaxonMatchQuery> queryList = new ArrayList<>(queries.values());

		for (int start = 0; start < queryList.size(); start += NAME_MATCH_BATCH_SIZE) {
			List<TaxonMatchQuery> chunk = new ArrayList<>(
					queryList.subList(start, Math.min(start + NAME_MATCH_BATCH_SIZE, queryList.size())));
			try {
				Object raw = esServicesApi.bulkMatch(chunk);
				if (!(raw instanceof List)) {
					logger.warn("Bulk match returned unexpected type for batch starting at {}", start);
					continue;
				}
				// Newer esmodule clients return typed objects: the rest of this class reads maps
				List<List<Object>> matched = JSON.convertValue(raw, new TypeReference<List<List<Object>>>() {
				});
				if (matched.size() != chunk.size()) {
					logger.warn("Bulk match returned {} results for {} queries", matched.size(), chunk.size());
				}
				for (int i = 0; i < Math.min(matched.size(), chunk.size()); i++) {
					List<Object> m = matched.get(i);
					if (m != null && !m.isEmpty()) {
						TaxonMatchQuery q = chunk.get(i);
						results.put(matchKey(q.getScientificText(), q.getCanonicalText()), m);
					}
				}
			} catch (Exception e) {
				logger.error("Bulk match failed for batch starting at {}: {}", start, e.getMessage());
			}
		}
		return results;
	}

	private static List<Object> lookupMatches(Map<String, List<Object>> matchResults, String scientificText,
			String canonicalText) {
		List<Object> m = matchResults.get(matchKey(scientificText, canonicalText));
		return m != null ? m : new ArrayList<>();
	}

	private Map<Long, Long> fetchSpeciesIds(List<Long> taxonConceptIds) {
		Map<Long, Long> result = new HashMap<>();
		if (taxonConceptIds.isEmpty()) {
			return result;
		}
		try {
			Object raw = esServicesApi.getBulkSpeciesIds(taxonConceptIds);
			if (raw instanceof Map) {
				for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
					if (e.getKey() != null && e.getValue() instanceof Number) {
						result.put(Long.valueOf(e.getKey().toString()), ((Number) e.getValue()).longValue());
					}
				}
			} else {
				logger.warn("Bulk species id lookup returned unexpected type");
			}
		} catch (Exception e) {
			logger.error("Bulk species id lookup failed for {} taxa: {}", taxonConceptIds.size(), e.getMessage());
		}
		return result;
	}

	private Map<String, ParsedName> bulkParseNames(Collection<String> names) {
		Map<String, ParsedName> result = new HashMap<>();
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
						result.put(chunk.get(i), parsed.get(i));
					}
				}
			} catch (Exception e) {
				logger.error("Bulk name parsing failed for batch starting at {}: {}", start, e.getMessage());
			}
		}
		return result;
	}

}
