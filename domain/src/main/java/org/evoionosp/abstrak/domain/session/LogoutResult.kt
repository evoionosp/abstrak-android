package org.evoionosp.abstrak.domain.session

data class LogoutResult(
    val failures: List<LogoutStepFailure>,
) {
    val failedSteps: List<LogoutStep> get() = failures.map { it.step }
    val isFullyClean: Boolean get() = failures.isEmpty()
}

/** A step of a logout or an account cleanup that failed, with what it failed with, for the caller to log. */
data class LogoutStepFailure(
    val step: LogoutStep,
    val cause: Throwable,
)
