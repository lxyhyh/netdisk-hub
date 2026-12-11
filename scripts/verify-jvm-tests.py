#!/usr/bin/env python3
"""校验 Kotlin JVM 单元测试的实测结果。

用法：
    python3 scripts/verify-jvm-tests.py [测试结果目录]

默认读取 app/build/test-results/testDebugUnitTest。校验项（任一不满足即 exit 1）：
  1. 目录里至少有一个 TEST-*.xml
  2. 合计 tests >= MIN_TESTS
  3. 合计 failures == 0、errors == 0、skipped == 0
  4. REQUIRED_CASES 里每个用例名都真实出现在报告中（防止某个测试类被删/被改名后
     只剩零散用例仍然"通过"）
  5. app/build/reports/tests 下的 HTML 报告存在（报告上传依赖它）
"""

import glob
import os
import sys
import xml.etree.ElementTree as ET

MIN_TESTS = 174

RESULT_DIR = "app/build/test-results/testDebugUnitTest"
HTML_DIR = "app/build/reports/tests/testDebugUnitTest"

REQUIRED_CASES = [
    "plainProviderIdIsKeptAsIs",
    "dashesAndUnderscoresAreAllowed",
    "pathSeparatorsAndDotsBecomeUnderscores",
    "emptyAndUnicodeInputsStayInTheAsciiRange",
    "rootTitleUsesTheSpaceName",
    "titleFallsBackToTheProviderName",
    "emptyNamesProduceADefaultTitle",
    "subdirectoryTitleUsesTheDirectoryName",
    "defaultSpaceIsMarkedInTheMenu",
    "onlyTheSelectedSortOptionCarriesADirection",
    "directionSuffixMatchesAscending",
    "subdirectoryLocationListsAncestors",
    "refreshLabelReflectsProgress",
    "everyFileKindHasAnIcon",
    "fileNameMapsToAKindThatHasAnIcon",
    "trimmedSpaceNameTreatsBlankAsAbsent",
    "providerFallbackNeverReturnsAnEmptyTitle",
    "rootLocationShowsTheProviderNameOnce",
    "darkThemeSelectsTheDarkColorScheme",
    "lightThemeSelectsTheLightColorScheme",
    "theTwoSchemesAreNotTheSameObject",
    "savedSessionIsRestoredOnStartupAndLoadsTheFirstDirectory",
    "restoreRunsOnlyOnceEvenIfCalledRepeatedly",
    "withoutASavedSessionNothingHappens",
    "networkFailureKeepsTheSavedSessionAndAllowsRetry",
    "revokedCredentialsClearTheSavedSession",
    "invalidSessionClearsTheSavedSession",
    "nonAuthFailuresKeepTheSavedSession",
    "loginSuccessSavesTheSession",
    "failedSaveIsReportedInsteadOfPretended",
    "logoutClearsTheSavedSession",
    "loggingOutDuringRestoreDiscardsTheLateResult",
    "onlyOneSpaceMeansNoSpaceSelector",
    "unknownCurrentSpaceFallsBackToTheFirstOne",
    "everySortOptionHasAMenuLabel",
    "logoutIsConfirmedBeforeItHappens",
    "searchLabelsAreDistinct",
    "loadMoreLabelReflectsProgress",
    "missingModifiedTimeLeavesTheAuxiliaryLineEmpty",
    "emptyDirectoryHasNoCountLabel",
    "simplifiedChineseMapsToZhCn",
    "traditionalChineseFallsBackToZhHk",
    "anyNonChineseLanguageMapsToEnglish",
    "pageUrlCarriesTheOfficialAppIdAndLanguage",
    "successCarriesTicketAndToken",
    "successWithoutTicketIsRejected",
    "successWithoutTicketKeyIsRejected",
    "successWithoutRandstrKeyIsRejected",
    "successWithoutRandstrIsRejected",
    "cancelledRetIsReportedAsCancellation",
    "failureCarriesTheServerMessage",
    "everyFieldIsCarriedOver",
    "machineNameIsNotRegeneratedDuringAssembly",
    "rawPlatformFieldsAreCopiedIntoTheSnapshot",
    "nullPlatformFieldsBecomeEmptyStringsNotPlaceholders",
    "humanVerificationOpensTheChallengePanelWithoutBypass",
    "challengeResultResumesTheSameLogin",
    "dismissingTheChallengeDoesNotRetryTheLogin",
    "challengeWithoutAPendingLoginIsIgnored",
    "successReturnsValue",
    "failureReturnsError",
    "networkIsRetryable",
    "rateLimitedIsRetryableAndCarriesDelay",
    "everyOtherKindIsNotRetryable",
    "errorKindHasExactlyTenCategories",
    "allTenRustVariantsMapToDistinctCategories",
    "unknownHandleFailsWithInvalidSession",
    "handleFromAnotherInstanceIsRejected",
    "closeIsIdempotent",
    "closingReleasesPreviouslyKnownHandles",
    "requestOnUnknownHandleIsRejectedBeforeTouchingRust",
    "handleToStringDoesNotLeakSecret",
    "everyHandleOperationRejectsAnUnknownHandle",
    "rejectionHappensBeforeAnyRustCall",
    "closingTheFacadeDropsEveryHandle",
    "freshStateShowsTheLoginScreenAndSendsNothing",
    "blankAccountAndPasswordAreRejectedBeforeAnyRequest",
    "repeatedClicksWhileLoggingInAreIgnored",
    "successfulLoginKeepsTheSessionAndClearsThePassword",
    "successfulLoginLoadsTheRootDirectoryAutomatically",
    "failedLoginShowsAMappedMessageAndClearsThePassword",
    "enteringAndLeavingDirectoriesKeepsProviderPathsVerbatim",
    "refreshReloadsTheCurrentDirectoryFromTheFirstPage",
    "pagingKeepsTheCursorAndAppendsEntries",
    "emptyDirectoryIsAStateNotAnError",
    "directoryFailureIsSurfacedAsAMappedMessage",
    "downloadCopiesTheTempFileIntoTheSaveTarget",
    "downloadFailureIsReportedAndLeavesNoNoticeOfSuccess",
    "copyFailureIsReportedSeparately",
    "missingSaveTargetIsReportedInsteadOfCrashing",
    "logoutClosesTheSessionAndReturnsToTheLoginScreen",
    "closeReleasesTheSessionAndTheGateway",
    "blockingCallsRanOffTheCallingThread",
    "listingWithoutASessionFailsInsteadOfCallingTheGateway",
    "spacesAreLoadedAfterLoginWithoutBlockingTheListing",
    "spaceListingFailureDoesNotBlockTheDirectory",
    "selectingASpaceReloadsTheRootDirectory",
    "selectingTheCurrentSpaceDoesNothing",
    "failedSpaceSelectionKeepsTheCurrentSpace",
    "emptyAccountAndPasswordAreBothReported",
    "whitespaceOnlyIsTreatedAsEmpty",
    "onlyTheMissingFieldIsReported",
    "filledFormIsValid",
    "fixedCategoriesUseFixedText",
    "humanVerificationPointsToTheVerificationPanel",
    "detailBearingCategoriesKeepTheDetail",
    "everyCategoryHasAMessage",
    "smallValuesUseBytes",
    "largerValuesUseBinaryUnits",
    "negativesCollapseToZero",
    "rootIsTheStartingPoint",
    "descendingAppendsTheProviderPathVerbatim",
    "ascendingNeverGoesAboveRoot",
    "canGoUpOnlyBelowRoot",
    "extensionIsLowercasedAndStripped",
    "hiddenFileHasNoExtension",
    "trailingDotIsNotAnExtension",
    "nameWithoutDotHasNoExtension",
    "directoryIgnoresTheExtension",
    "knownExtensionMapsToItsKind",
    "unknownExtensionFallsBackToOther",
    "everyKindHasALabelExceptFolder",
    "blankQueryKeepsEveryEntry",
    "queryMatchesNameIgnoringCase",
    "queryWithoutMatchReturnsEmpty",
    "foldersAlwaysComeFirst",
    "descendingReversesWithinEachBlock",
    "sizeOrderingUsesBytes",
    "missingModifiedTimeSortsFirst",
    "missingModifiedTimeFormatsToEmpty",
    "presentModifiedTimeFormatsToMinutes",
    "busyEntryShowsDownloadingState",
    "metaLineIsTheModifiedTimeOnly",
    "sizeLabelOnlyAppliesToFiles",
    "rootBreadcrumbIsAllFiles",
    "breadcrumbUsesTheLastSegment",
    "breadcrumbWithoutSlashKeepsTheWholePath",
    "emptyBreadcrumbFallsBackToThePath",
    "emptyMessageDependsOnTheQuery",
    "countLabelShowsMatchesWhileSearching",
    "everySortOptionHasALabel",
    "jumpingTruncatesTheTrail",
    "jumpingOutOfRangeKeepsTheTrail",
    "visibleEntriesSortAndFilterTogether",
    "searchingFiltersLocallyWithoutAnyRequest",
    "clearingTheQueryRestoresEveryEntry",
    "sortingByTheSameOptionFlipsTheDirection",
    "sortingByAnotherOptionStartsAscending",
    "breadcrumbJumpReturnsToAnEarlierLevel",
    "breadcrumbJumpToTheCurrentLevelDoesNotReload",
]


def main() -> int:
    result_dir = sys.argv[1] if len(sys.argv) > 1 else RESULT_DIR
    files = sorted(glob.glob(os.path.join(result_dir, "TEST-*.xml")))
    if not files:
        print("::error::no TEST-*.xml under %s" % result_dir)
        return 1

    total = failures = errors = skipped = 0
    seen = set()
    for path in files:
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as exc:
            print("::error::cannot parse %s: %s" % (path, exc))
            return 1
        suites = [root] if root.tag == "testsuite" else root.findall("testsuite")
        for suite in suites:
            total += int(suite.get("tests", "0"))
            failures += int(suite.get("failures", "0"))
            errors += int(suite.get("errors", "0"))
            skipped += int(suite.get("skipped", "0"))
            for case in suite.iter("testcase"):
                # JUnit XML 里的 name 不是裸方法名：Kotlin/JUnit5 通过 Gradle 产出的是
                # "方法名()" 形式（参数化用例还会带 "(类型)"）。这里统一归一化，
                # 否则必备用例名永远对不上。
                name = case.get("name", "")
                seen.add(name)
                normalized = name.split("(")[0].strip()
                if normalized:
                    seen.add(normalized)
        print("%-70s tests=%s failures=%s errors=%s skipped=%s"
              % (os.path.basename(path), suite.get("tests"), suite.get("failures"),
                 suite.get("errors"), suite.get("skipped")))

    print("kotlin totals: tests=%d failures=%d errors=%d skipped=%d"
          % (total, failures, errors, skipped))

    problems = []
    if total < MIN_TESTS:
        problems.append("tests %d < required %d" % (total, MIN_TESTS))
    if failures != 0:
        problems.append("failures %d != 0" % failures)
    if errors != 0:
        problems.append("errors %d != 0" % errors)
    if skipped != 0:
        problems.append("skipped %d != 0 (stage 1 forbids skipping cases)" % skipped)
    missing = [c for c in REQUIRED_CASES if c not in seen]
    if missing:
        problems.append("missing required cases: %s" % ", ".join(missing))
    if not os.path.isdir(HTML_DIR):
        problems.append("HTML report directory missing: %s" % HTML_DIR)

    if problems:
        for p in problems:
            print("::error::%s" % p)
        return 1
    print("kotlin test gate OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())