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

# 已有用例不得减少。演进：174 → 190（T-208 导航契约 16 条）→ 205（呈现侧
# BrowseLabels 为虚拟根 / 位置菜单 / 返回文案 +15）→ 234（状态层接线：
# AppNavigationTest 21 条 + NavigationContractTest 补到 24 条）→ 241
# （t5 拆分 loadMore：PagingTest 7 条，降低 AppController.loadMore 的 CRAP）
# → 247（真机反馈修复：RefreshStateTest 6 条，刷新指示器 / 保留旧列表语义）。
# 只准上调：下调等于允许悄悄删测试（AGENTS.md 第 15 条）。
MIN_TESTS = 247

RESULT_DIR = "app/build/test-results/testDebugUnitTest"
HTML_DIR = "app/build/reports/tests/testDebugUnitTest"

REQUIRED_CASES = [
    "plainProviderIdIsKeptAsIs",
    "dashesAndUnderscoresAreAllowed",
    "pathSeparatorsAndDotsBecomeUnderscores",
    "nonAsciiInputsAreReplacedByteByByte",
    "rootTitleUsesTheSpaceName",
    "titleFallsBackToTheProviderName",
    "emptyNamesProduceADefaultTitle",
    "subdirectoryTitleUsesTheDirectoryName",
    "defaultSpaceIsMarkedInHubRoot",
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
    # T-208 统一文件树导航契约（NavigationContractTest，16 条）。
    # 这些用例名是「导航态 + 返回目标 + 条目可用操作」的唯一自动化证据，
    # 删改任意一条都要先确认 T-208 的 A 档验收仍然成立。
    "hubRootBackTargetExitsTheApp",
    "spaceRootBackTargetReturnsToHubRoot",
    "firstLevelDirectoryBackTargetReturnsToItsSpaceRoot",
    "nestedDirectoryBackTargetReturnsToTheParentDirectory",
    "canSearchIsFalseOnlyAtHubRoot",
    "spaceEntryOnlyOffersEnter",
    "remoteDirectoryEntryOffersEnterOnly",
    "remoteFileEntryOffersDownloadOnly",
    "spaceEntriesNeverCarryDirectoryOperations",
    "hubRootListsEverySpaceAsItsOwnEntryType",
    "spaceDirectoryListsRemoteEntriesOfThatSpace",
    "spaceRootListsRemoteEntriesOfTheEnteredSpace",
    "hubRootIgnoresTheQueryWhenListingSpaceEntries",
    "spaceIdOfIsNullAtHubRoot",
    "remoteEntryConversionKeepsTheProviderPathVerbatim",
    "parentPathStopsAtTheRoot",
    # T-208 状态层接线（AppNavigationTest + NavigationContractTest 追加）。
    # 纯函数契约正确不等于状态机按契约走：这 7 条断言的是「AppController 真的
    # 写 nav / 真的按 backTarget 返回」，是 A 档 A1「三档返回目标由测试覆盖」
    # 的落地证据，删掉等于让 T-208 回到「契约对、接线没测」的状态。
    "loginLandsOnTheHubRoot",
    "enteringASpaceMovesToItsSpaceRoot",
    "goHubRootReturnsToTheSpaceList",
    "backFromASpaceRootReturnsToTheHubRoot",
    "backAtTheHubRootIsANoOp",
    "refreshAtTheHubRootReloadsTheSpaces",
    "trailEndsAtTheCurrentDirectory",
    # t5：把 loadMore 的决策抽成纯函数 pagingRequestOf 后的回归断言。
    # 纯函数可测不等于接线没退化，这两条一起保证「虚拟根不翻页」与
    # 「翻页按导航态路径、不按 trail」仍然成立。
    "hubRootNeverPages",
    "noMorePagesMeansNoRequest",
    "alreadyLoadingMoreMeansNoRequest",
    "missingCursorMeansNoRequest",
    "spaceRootPagesTheRootPath",
    "directoryPagesTheNavigationPathNotTheTrail",
    # 真机反馈修复（t9）：下拉刷新必须有即时反馈且不丢旧列表。
    # 这 6 条锁住 refreshing 状态机：同步置位 / 成功清除 / 失败走 Snackbar
    # 并保留旧列表 / 虚拟根与空目录同样反馈 / 无会话出口不能卡在 true。
    "refreshShowsIndicatorSynchronouslyAndKeepsOldEntries",
    "refreshFailureClearsIndicatorAndShowsAnErrorNotice",
    "emptyDirectoryRefreshStillShowsIndicator",
    "hubRootRefreshShowsIndicatorAndKeepsSpaces",
    "hubRootRefreshFailureClearsIndicatorAndKeepsSpaces",
    "refreshWithoutASessionDoesNotStickTheIndicator",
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