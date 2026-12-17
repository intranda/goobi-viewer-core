/*
 * This file is part of the Goobi viewer - a content presentation and management
 * application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation; either version 2 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.api.rest.model.tasks;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONException;

import io.goobi.viewer.api.rest.model.SitemapRequestParameters;
import io.goobi.viewer.api.rest.model.ToolsRequestParameters;
import io.goobi.viewer.api.rest.v1.tasks.TasksResource;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.AccessDeniedException;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.job.JobStatus;
import io.goobi.viewer.model.job.TaskType;
import io.goobi.viewer.model.job.upload.UploadJob;
import io.goobi.viewer.model.search.SearchHitsNotifier;
import io.goobi.viewer.model.security.tickets.AccessTicket;
import io.goobi.viewer.model.sitemap.SitemapBuilder;
import io.goobi.viewer.model.statistics.usage.StatisticsIndexTask;
import io.goobi.viewer.servlets.utils.ServletUtils;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Manages (possibly timeconsuming) {@link Task tasks} within the viewer which can be triggered and monitored via the {@link TasksResource}. The tasks
 * are not executed sequentially or queued in any way, except through the limit of the internal thread pool (5 parallel tasks)
 *
 * @author Florian Alpers
 */
public class TaskManager {

    private static final Logger logger = LogManager.getLogger(TaskManager.class);

    private static final String ERROR_IN_JOB = "Error in job {}: {}";

    private final ConcurrentHashMap<Long, Task> tasks = new ConcurrentHashMap<>();
    private final ExecutorService executorService = Executors.newFixedThreadPool(5);
    private final Duration timeToLive;

    /**
     * Creates new JobManager.
     *
     * @param jobLiveTime The guaranteed live time of jobs in the jobManager
     */
    public TaskManager(Duration jobLiveTime) {
        this.timeToLive = jobLiveTime;
    }

    public Long addTask(Task job) {
        cleanOldTasks();
        tasks.put(job.getId(), job);
        return job.getId();
    }

    /**
     * Clean out all jobs that are older than {@link #timeToLive}.
     */
    private void cleanOldTasks() {
        this.tasks.values()
                .stream()
                .filter(
                        job -> job.getTimeCreated().isBefore((DateTools.now().minus(timeToLive))))
                .map(Task::getId)
                .forEach(this::removeTask);
    }

    public Task getTask(long jobId) {
        return tasks.get(jobId);
    }

    public Task removeTask(long jobId) {
        return tasks.remove(jobId);
    }

    public Future triggerTaskInThread(long jobId, HttpServletRequest request) {
        Task job = tasks.get(jobId);
        if (job != null) {
            logger.debug("Submitting task '{}' to ThreadPool ({} of {} threads in use)", job, getActiveThreads(executorService), 5);
            return executorService.submit(() -> job.doTask(request));
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * @param pool executor service to query
     * @return Number of active threads
     */
    private static int getActiveThreads(ExecutorService pool) {
        if (pool instanceof ThreadPoolExecutor) {
            return ((ThreadPoolExecutor) pool).getActiveCount();
        }

        return -1;
    }

    public List<Task> getTasks(TaskType type) {
        return this.tasks.values().stream().filter(job -> job.getType() == type).collect(Collectors.toList());
    }

    public List<Task> getTasks() {
        return this.tasks.values().stream().collect(Collectors.toList());
    }

    /**
     * Shuts down the internal thread pool. Attempts to stop running tasks; waits up to 5 seconds
     * for threads to terminate. Should be called from the servlet context listener on undeploy.
     * @should stop the executor service
     * @should stop executor service
     */
    public void shutdown() {
        executorService.shutdownNow();
        try {
            if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                logger.warn("TaskManager executor did not terminate within 5 seconds");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * @return true if the internal executor service has been shut down
     */
    public boolean isShutdown() {
        return executorService.isShutdown();
    }

    /**
     * @param type task type for which to create the handler
     * @return BiConsumer&lt;HttpServletRequest, Task&gt;
     */
    public static BiConsumer<HttpServletRequest, Task> createTask(TaskType type) {
        switch (type) {
            case NOTIFY_SEARCH_UPDATE:
                return (request, job) -> {
                    try {
                        new SearchHitsNotifier().sendNewHitsNotifications();
                    } catch (DAOException | PresentationException | IndexUnreachableException | ViewerConfigurationException e) {
                        logger.error(ERROR_IN_JOB, job.getId(), e.toString());
                        job.setError(e.toString());
                    }
                };
            case PURGE_EXPIRED_DOWNLOAD_TICKETS:
                return (request, job) -> {
                    try {
                        deleteExpiredDownloadTickets();
                    } catch (DAOException e) {
                        logger.error(ERROR_IN_JOB, job.getId(), e.toString());
                        job.setError(e.getMessage());
                    }
                };
            case UPDATE_SITEMAP:
                return (request, job) -> {

                    SitemapRequestParameters params = Optional.ofNullable(job.getParams())
                            .filter(SitemapRequestParameters.class::isInstance)
                            .map(p -> (SitemapRequestParameters) p)
                            .orElse(null);

                    String viewerRootUrl = ServletUtils.getServletPathWithHostAsUrlFromRequest(request);
                    String outputPath = params.getOutputPath();
                    if (StringUtils.isBlank(outputPath)) {
                        outputPath = request.getServletContext().getRealPath("/");
                    }
                    try {
                        new SitemapBuilder(request).updateSitemap(outputPath, viewerRootUrl);
                    } catch (AccessDeniedException | JSONException | PresentationException e) {
                        logger.error(ERROR_IN_JOB, job.getId(), e.toString());
                        job.setError(e.getMessage());
                    }
                };
            case UPDATE_DATA_REPOSITORY_NAMES:
                return (request, job) -> {
                    ToolsRequestParameters params = Optional.ofNullable(job.getParams())
                            .filter(ToolsRequestParameters.class::isInstance)
                            .map(p -> (ToolsRequestParameters) p)
                            .orElse(null);
                    IndexAccess.unrestricted(UnrestrictedUse.INDEX_MAINTENANCE)
                            .updateDataRepositoryNames(params.getPi(), params.getDataRepositoryName());
                    // Reset access condition and view limit for record
                    DataManager.getInstance().getRecordLockManager().emptyCacheForRecord(params.getPi());
                };
            case UPDATE_UPLOAD_JOBS:
                return (request, job) -> {
                    try {
                        updateDownloadJobs();
                    } catch (DAOException | IndexUnreachableException | PresentationException e) {
                        logger.error(ERROR_IN_JOB, job.getId(), e.toString());
                        job.setError(e.getMessage());
                    }
                };
            case INDEX_USAGE_STATISTICS:
                return (request, job) -> {
                    try {
                        new StatisticsIndexTask().startTask();
                    } catch (DAOException | IOException e) {
                        logger.error(ERROR_IN_JOB, job.getId(), e.toString());
                        job.setError(e.getMessage());
                    }
                };
            default:
                return (request, job) -> {
                    //
                };
        }
    }

    /**
     * Removes all expired access tickets from the database, regardless of their type.
     *
     * @return count Number of deleted rows
     * @throws DAOException if a database error occurs
     * @should delete all expired tickets
     * @should delete expired tickets of every type
     */
    static int deleteExpiredDownloadTickets() throws DAOException {
        int count = 0;
        for (AccessTicket ticket : DataManager.getInstance()
                .getDao()
                .getActiveTickets(0, Integer.MAX_VALUE, null, false, null)) {
            if (ticket.isExpired() && DataManager.getInstance().getDao().deleteTicket(ticket)) {
                count++;
            }
        }
        logger.info("{} expired access tickets removed.", count);

        return count;
    }

    /**
     * 
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    static void updateDownloadJobs() throws DAOException, IndexUnreachableException, PresentationException {
        int countChecked = 0;
        int countUpdated = 0;
        for (UploadJob uj : DataManager.getInstance().getDao().getUploadJobsWithStatus(JobStatus.WAITING)) {
            if (uj.updateStatus()) {
                DataManager.getInstance().getDao().updateUploadJob(uj);
                countUpdated++;
            }
            countChecked++;
        }
        logger.debug("{} upload jobs checked, {} updated.", countChecked, countUpdated);
    }
}