/** */
package com.strandls.taxonomy.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import org.glassfish.jersey.media.multipart.FormDataBodyPart;
import org.glassfish.jersey.media.multipart.FormDataMultiPart;

import com.strandls.activity.pojo.Activity;
import com.strandls.activity.pojo.CommentLoggingData;
import com.strandls.taxonomy.pojo.SynonymData;
import com.strandls.taxonomy.pojo.TaxonomicNames;
import com.strandls.taxonomy.pojo.TaxonomyDefinition;
import com.strandls.taxonomy.pojo.request.TaxonomyPositionUpdate;
import com.strandls.taxonomy.pojo.request.TaxonomySave;
import com.strandls.taxonomy.pojo.request.TaxonomyStatusUpdate;
import com.strandls.taxonomy.pojo.response.BatchUpload;
import com.strandls.taxonomy.pojo.response.NameMatching;
import com.strandls.taxonomy.pojo.response.TaxonomyDefinitionShow;
import com.strandls.taxonomy.pojo.response.TaxonomyElasticNameListResponse;
import com.strandls.taxonomy.pojo.response.TaxonomyNameListResponse;
import com.strandls.taxonomy.pojo.response.TaxonomySearch;
import com.strandls.taxonomy.service.exception.TaxonCreationException;
import com.strandls.taxonomy.util.TaxonomyListMinimalData;
import com.strandls.utility.ApiException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * @author vilay
 */
public interface TaxonomyDefinitionSerivce {

	public TaxonomyDefinition fetchById(Long id);

	public TaxonomyDefinitionShow getTaxonomyDetails(Long id);

	public TaxonomyDefinition save(HttpServletRequest request, TaxonomySave taxonomySave) throws ApiException;

	public List<TaxonomyDefinition> saveList(HttpServletRequest request, List<TaxonomySave> taxonomyList)
			throws ApiException;

	public TaxonomyDefinition save(TaxonomyDefinition taxonomyDefinition);

	public Map<String, Object> uploadFile(HttpServletRequest request, FormDataMultiPart multiPart)
			throws IOException, ApiException, ExecutionException;

	public NameMatching nameMatching(FormDataBodyPart filePart, Integer index, Integer synonym, Integer cname, String rank) throws IOException;

	public TaxonomicNames findSynonymCommonName(Long taxonId);

	public List<TaxonomyDefinition> updateAddSynonym(HttpServletRequest request, Long speciesId, Long taxonId,
			SynonymData synonymData);

	public List<TaxonomyDefinition> deleteSynonym(HttpServletRequest request, Long speciesId, Long taxonId,
			Long synonymId);

	public TaxonomySearch getByNameSearch(String scientificName, String rankName) throws ApiException;

	public TaxonomyDefinitionShow updateName(HttpServletRequest request, Long taxonId, String taxonName)
			throws ApiException;

	public TaxonomyDefinitionShow updateStatus(HttpServletRequest request, TaxonomyStatusUpdate taxonomyStatusUpdate)
			throws ApiException, TaxonCreationException;

	public TaxonomyDefinitionShow updatePosition(HttpServletRequest request,
			TaxonomyPositionUpdate taxonomyPositionUpdate);

	public TaxonomyNameListResponse getTaxonomyNameList(Long taxonId, Long classificationId, String rankList,
			String statusList, String positionList, Integer limit, Integer offset) throws IOException;

	public Activity logComment(HttpServletRequest request, CommentLoggingData loggingData);

	public Map<String, TaxonomyDefinition> updateItalicisedForm();

	public TaxonomyDefinition transferSynonyms(HttpServletRequest request, Long taxonId, Long prevTaxonId,
			List<Long> synonymIds, Boolean selectAll);

	public TaxonomyDefinition transferCommonNames(HttpServletRequest request, Long taxonId, Long prevTaxonId,
			List<Long> commonNameIds, Boolean selectAll);

	public TaxonomyElasticNameListResponse getEsTaxonList(HttpServletRequest request, Long taxonId, String rankList,
			String statusList, String positionList, Integer limit, Long offsetId, String offsetPath);


	public TaxonomyElasticNameListResponse getEsTaxonList(HttpServletRequest request, Long taxonId, String rankList,
			String statusList, String positionList, Integer limit, Long offsetId, String offsetPath,
			boolean includeAggregation);

	public void csvDownload(HttpServletRequest request, Long taxonId, String rankList, String statusList,
			String positionList, String url, String authorId);

	public List<BatchUpload> assignUpload(HttpServletRequest request, FormDataBodyPart filePart) throws IOException;

	/**
	 * Same as {@link #assignUpload(HttpServletRequest, FormDataBodyPart)}, reading
	 * the name source ID / via datasource / match ID / match database name from the
	 * given 0-based columns of the Given Names sheet. A null column was not mapped
	 * and leaves that value empty.
	 */
	public List<BatchUpload> assignUpload(HttpServletRequest request, FormDataBodyPart filePart,
			Integer nameSourceIdCol, Integer viaDatasourceCol, Integer matchIdCol, Integer matchDatabaseNameCol)
			throws IOException;

	public String batchUpload(HttpServletRequest request, List<BatchUpload> confirmRequests);
}
