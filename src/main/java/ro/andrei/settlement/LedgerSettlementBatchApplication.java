package ro.andrei.settlement;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point. One invocation settles one business date.
 *
 * <p>{@code run.date} is the identifying job parameter: re-running with the same value
 * resumes the failed execution from its last committed chunk, running it again after a
 * completed execution is a no-op. A new date starts a fresh job instance.
 */
@SpringBootApplication
public class LedgerSettlementBatchApplication implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(LedgerSettlementBatchApplication.class);
    private static final String JOB_NAME = "settlementJob";
    private static final String RUN_DATE = "run.date";

    private final JobLauncher jobLauncher;
    private final Job settlementJob;
    private final JobExplorer jobExplorer;

    public LedgerSettlementBatchApplication(JobLauncher jobLauncher,
                                            @Qualifier("settlementJob") Job settlementJob,
                                            JobExplorer jobExplorer) {
        this.jobLauncher = jobLauncher;
        this.settlementJob = settlementJob;
        this.jobExplorer = jobExplorer;
    }

    public static void main(String[] args) {
        SpringApplication.run(LedgerSettlementBatchApplication.class, args);
    }

    @Override
    public void run(String... args) {
        String runDate = parseRunDate(args);
        JobParameters parameters = new JobParametersBuilder()
                .addString(RUN_DATE, runDate)
                .toJobParameters();

        JobExecution previous = findExecution(runDate);
        if (previous != null && previous.getStatus() == BatchStatus.COMPLETED) {
            log.info("run.date={} already settled by execution {}; pass a new date to settle again",
                    runDate, previous.getId());
            return;
        }
        if (previous != null) {
            log.info("resuming execution {} for run.date={} from its last committed chunk",
                    previous.getId(), runDate);
        }

        JobExecution execution = launch(parameters);
        execution.getFailureExceptions().forEach(error -> log.error("settlement failure", error));

        for (StepExecution step : execution.getStepExecutions()) {
            log.info("step={} read={} written={} processSkips={} commits={}",
                    step.getStepName(), step.getReadCount(), step.getWriteCount(),
                    step.getProcessSkipCount(), step.getCommitCount());
        }

        if (execution.getStatus() != BatchStatus.COMPLETED) {
            throw new IllegalStateException("settlement ended with " + execution.getStatus()
                    + " for run.date=" + runDate + "; rerun with the same --run.date to resume");
        }
        log.info("settlement finished for run.date={}", runDate);
    }

    private JobExecution launch(JobParameters parameters) {
        try {
            return jobLauncher.run(settlementJob, parameters);
        } catch (JobExecutionAlreadyRunningException | JobRestartException
                 | JobInstanceAlreadyCompleteException | JobParametersInvalidException e) {
            throw new IllegalStateException("could not start settlement job: " + e.getMessage(), e);
        }
    }

    private String parseRunDate(String... args) {
        for (String arg : args) {
            if (arg.startsWith("--" + RUN_DATE + "=")) {
                String value = arg.substring(RUN_DATE.length() + 3);
                try {
                    return LocalDate.parse(value).toString();
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("--run.date must be ISO-8601 (yyyy-MM-dd): " + value, e);
                }
            }
        }
        return LocalDate.now().toString();
    }

    private JobExecution findExecution(String runDate) {
        List<JobInstance> instances = jobExplorer.getJobInstances(JOB_NAME, 0, 10);
        for (JobInstance instance : instances) {
            for (JobExecution execution : jobExplorer.getJobExecutions(instance)) {
                if (runDate.equals(execution.getJobParameters().getString(RUN_DATE))) {
                    return execution;
                }
            }
        }
        return null;
    }
}
