"use client";

import React, { useState, useEffect, useMemo, useCallback } from "react";
import { TestItem, PracticeQuestion } from "./types";
import {
  createMockTest,
  deleteMockTest,
  fetchAdminCollections,
  fetchAdminMockTests,
  fetchMockTestQuestions,
  fetchMockTestScoringConfig,
  MockTestInput,
  updateMockTest,
  type MockTestCollectionItem,
} from "@/lib/api/mockTests";
import { roundToeicScoreTo5, type MockTestScoringConfig } from "@/lib/mockTestScoring";

import {
  MockTestHeader,
  MockTestAdminTab,
} from "@/components/admin/content/mock-tests/MockTestHeader";
import { MockTestCardGrid } from "@/components/admin/content/mock-tests/MockTestCardGrid";
import {
  MockTestSubmissionsView,
  MockTestScoreConversionView,
  MockTestCollectionsView,
} from "@/components/admin/content/mock-tests/MockTestViews";
import { MockTestDetailModal } from "@/components/admin/content/mock-tests/MockTestDetailModal";
import { MockTestAuditWorkspace } from "@/components/admin/content/mock-tests/MockTestAuditWorkspace";
import { MockTestDeleteModal } from "@/components/admin/content/mock-tests/MockTestDeleteModal";
import { MockTestCreateModal } from "@/components/admin/content/mock-tests/MockTestCreateModal";
import { MockTestBulkImportModal } from "@/components/admin/content/mock-tests/MockTestBulkImportModal";
import { MockTestComposeWizardModal } from "@/components/admin/content/mock-tests/MockTestComposeWizardModal";
import {
  getComposedTestDetail,
  publishComposedTest,
  unpublishComposedTest,
} from "@/lib/api/mock-test-compose";

export default function AdminMockTestsPage() {
  const [activeMainTab, setActiveMainTab] = useState<MockTestAdminTab>("tests");
  const [selectedVol, setSelectedVol] = useState<string>("all");
  const [searchQuery, setSearchQuery] = useState("");
  const [filterDifficulty, setFilterDifficulty] = useState<string>("ALL");
  const [viewMode, setViewMode] = useState<"table" | "grid">("table");

  const [allTests, setAllTests] = useState<TestItem[]>([]);
  const [collections, setCollections] = useState<MockTestCollectionItem[]>([]);
  const [scoringConfig, setScoringConfig] = useState<MockTestScoringConfig | null>(null);
  const [isLoadingTests, setIsLoadingTests] = useState(true);
  const [testLoadError, setTestLoadError] = useState<string | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  // Chi tiết & Kiểm duyệt chuẩn Reading Admin
  const [detailModalTest, setDetailModalTest] = useState<TestItem | null>(null);
  const [detailQuestions, setDetailQuestions] = useState<PracticeQuestion[]>([]);
  const [auditTest, setAuditTest] = useState<TestItem | null>(null);
  const [auditQuestions, setAuditQuestions] = useState<PracticeQuestion[]>([]);

  // Modal Sửa / Import / Xóa
  const [showCreateTestModal, setShowCreateTestModal] = useState(false);
  const [showImportModal, setShowImportModal] = useState(false);
  const [showComposeModal, setShowComposeModal] = useState(false);
  const [composeInitialTestId, setComposeInitialTestId] = useState<number | null>(null);
  const [editingSevenPartTest, setEditingSevenPartTest] = useState<TestItem | null>(null);
  const [editingSevenPartQuestions, setEditingSevenPartQuestions] = useState<PracticeQuestion[]>([]);
  const [editingTest, setEditingTest] = useState<TestItem | null>(null);
  const [testFormTitle, setTestFormTitle] = useState("");
  const [testFormVolId, setTestFormVolId] = useState<string>("vol1");
  const [testFormDifficulty, setTestFormDifficulty] = useState<"Dễ" | "Khó" | "Trung bình" | "Vừa sức">("Trung bình");
  const [testFormDescription, setTestFormDescription] = useState("");
  const [testFormDuration, setTestFormDuration] = useState<number>(120);
  const [testFormStatus, setTestFormStatus] = useState<string>("PUBLISHED");
  const [deleteConfirmTest, setDeleteConfirmTest] = useState<TestItem | null>(null);

  const triggerToast = useCallback((msg: string) => {
    setToastMessage(msg);
    window.setTimeout(() => setToastMessage(null), 2800);
  }, []);

  const refreshTests = useCallback(async () => {
    setIsLoadingTests(true);
    try {
      const [testsData, collectionsData, scoringData] = await Promise.all([
        fetchAdminMockTests(),
        fetchAdminCollections().catch(() => []),
        fetchMockTestScoringConfig().catch(() => null),
      ]);
      setAllTests(testsData);
      setCollections(collectionsData);
      if (scoringData) setScoringConfig(scoringData);
      setTestLoadError(null);
    } catch (error) {
      setTestLoadError(error instanceof Error ? error.message : "Không thể tải danh sách đề thi.");
    } finally {
      setIsLoadingTests(false);
    }
  }, []);

  const notifyMockTestsUpdated = () => {
    if (typeof window === "undefined") return;
    window.dispatchEvent(new CustomEvent("toeic-mock-tests-updated"));
    try {
      localStorage.setItem("toeic_mock_tests_last_updated", Date.now().toString());
    } catch {}
  };

  useEffect(() => {
    void refreshTests();
  }, [refreshTests]);

  const currentTests = useMemo(() => {
    if (selectedVol === "all") return allTests;
    return allTests.filter((t) => t.volId === selectedVol);
  }, [selectedVol, allTests]);

  const filteredCurrentTests = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return currentTests.filter((t) => {
      const matchQuery = !q || t.title.toLowerCase().includes(q);
      const normalizedDiff =
        t.difficulty === "Dễ" || t.difficulty === "EASY"
          ? "Dễ"
          : t.difficulty === "Khó" || t.difficulty === "HARD"
            ? "Khó"
            : "Trung bình";
      const matchDifficulty = filterDifficulty === "ALL" || normalizedDiff === filterDifficulty;
      return matchQuery && matchDifficulty;
    });
  }, [currentTests, searchQuery, filterDifficulty]);

  const resolveCollectionName = useCallback(
    (volId?: string) => {
      const found = collections.find((c) => c.id === volId);
      if (found) return found.name;
      if (volId === "vol1" || volId === "ets2024") return "ETS 2024";
      if (volId === "vol2" || volId === "ets2023") return "ETS 2023";
      if (volId === "vol3" || volId === "ets2022") return "ETS 2022";
      return (volId || "TOEIC").toUpperCase();
    },
    [collections]
  );

  const loadQuestionsForTest = async (testId: number): Promise<PracticeQuestion[]> => {
    try {
      return await fetchMockTestQuestions(testId);
    } catch (err) {
      console.warn("Could not load questions for test:", testId, err);
      triggerToast("Không thể tải câu hỏi từ máy chủ.");
      return [];
    }
  };

  const handleOpenDetail = async (test: TestItem) => {
    triggerToast(`Đang tải chi tiết đề ${test.title}...`);
    const qs = await loadQuestionsForTest(test.id);
    setDetailQuestions(qs);
    setDetailModalTest(test);
  };

  const handleOpenAudit = async (test: TestItem) => {
    triggerToast(`Đang mở kiểm duyệt đề ${test.title}...`);
    const qs = await loadQuestionsForTest(test.id);
    setAuditQuestions(qs);
    setAuditTest(test);
  };

  const handleOpenReplaceSevenParts = async (test: TestItem) => {
    triggerToast(`Đang tải dữ liệu 7 Part của "${test.title}" để cập nhật...`);
    const qs = await loadQuestionsForTest(test.id);
    setEditingSevenPartTest(test);
    setEditingSevenPartQuestions(qs);
    setShowImportModal(true);
  };

  const handleOpenEditTest = (test: TestItem, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    if (test.creationSource === "QUESTION_BANK") {
      setComposeInitialTestId(test.id);
      setShowComposeModal(true);
      return;
    }
    setEditingTest(test);
    setTestFormTitle(test.title);
    setTestFormVolId(test.volId || collections[0]?.id || "vol1");
    setTestFormDifficulty((test.difficulty as "Dễ" | "Khó" | "Trung bình" | "Vừa sức") || "Trung bình");
    setTestFormDescription(test.description || "");
    setTestFormDuration(test.durationMinutes || 120);
    setTestFormStatus(test.status === "DRAFT" || test.status === "Bản nháp" ? "DRAFT" : "PUBLISHED");
    setShowCreateTestModal(true);
  };

  const toTestInput = (): MockTestInput => ({
    volId: testFormVolId,
    title: testFormTitle.trim(),
    difficulty: testFormDifficulty,
    description: testFormDescription.trim(),
    durationMinutes: testFormDuration,
    status: testFormStatus === "DRAFT" ? "DRAFT" : "PUBLISHED",
    keyVocab: editingTest?.keyVocab || [],
  });

  const handleToggleTestStatus = async (test: TestItem, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    const isCurrentlyDraft = test.status === "DRAFT" || test.status === "Bản nháp";
    const newStatus = isCurrentlyDraft ? "PUBLISHED" : "DRAFT";
    if (newStatus === "PUBLISHED" && (test.totalQuestions ?? 0) === 0) {
      triggerToast("Không thể xuất bản đề thi chưa có câu hỏi (0/200). Vui lòng nạp đủ câu hỏi trước.");
      return;
    }
    try {
      if (test.creationSource === "QUESTION_BANK") {
        const detail = await getComposedTestDetail(test.id);
        if (newStatus === "PUBLISHED") {
          if (!detail.validation.canPublish) {
            const firstErr =
              detail.validation.blockingErrors[0]?.message ||
              "Đề còn lỗi kiểm tra hợp lệ trước khi xuất bản.";
            triggerToast(`Chưa thể xuất bản đề Ngân hàng: ${firstErr}`);
            setComposeInitialTestId(test.id);
            setShowComposeModal(true);
            return;
          }
          await publishComposedTest(
            test.id,
            detail.test.version,
            detail.validation.customStructure
          );
        } else {
          await unpublishComposedTest(test.id, detail.test.version);
        }
        const syncedItem: TestItem = { ...test, status: newStatus };
        if (auditTest?.id === test.id) setAuditTest(syncedItem);
        if (detailModalTest?.id === test.id) setDetailModalTest(syncedItem);
        await refreshTests();
        notifyMockTestsUpdated();
        triggerToast(
          newStatus === "PUBLISHED"
            ? `Đã xuất bản đề Ngân hàng "${test.title}" cho học viên.`
            : `Đã chuyển đề Ngân hàng "${test.title}" về bản nháp.`
        );
        return;
      }

      const updated = await updateMockTest(test.id, {
        volId: test.volId || collections[0]?.id || "vol1",
        title: test.title,
        difficulty: test.difficulty || "Trung bình",
        description: test.description || "",
        durationMinutes: test.durationMinutes || 120,
        status: newStatus,
        keyVocab: test.keyVocab || [],
      });
      if (auditTest?.id === test.id) {
        setAuditTest(updated);
      }
      if (detailModalTest?.id === test.id) {
        setDetailModalTest(updated);
      }
      await refreshTests();
      notifyMockTestsUpdated();
      triggerToast(
        newStatus === "PUBLISHED"
          ? `Đã xuất bản đề "${test.title}" cho học viên.`
          : `Đã chuyển đề "${test.title}" về bản nháp.`
      );
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể cập nhật trạng thái đề thi.");
    }
  };

  const handleSaveTest = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!testFormTitle.trim()) {
      triggerToast("Vui lòng nhập tên đề thi thử.");
      return;
    }
    if (!testFormDescription.trim()) {
      triggerToast("Vui lòng nhập mô tả / hướng dẫn cho đề thi.");
      return;
    }
    if (testFormStatus === "PUBLISHED" && (!editingTest || (editingTest.totalQuestions ?? 0) === 0)) {
      triggerToast("Không thể xuất bản đề thi chưa có câu hỏi. Vui lòng lưu Bản nháp và nạp đủ 7 Part.");
      return;
    }
    try {
      const input = toTestInput();
      if (editingTest) {
        const updated = await updateMockTest(editingTest.id, input);
        if (auditTest?.id === editingTest.id) setAuditTest(updated);
        if (detailModalTest?.id === editingTest.id) setDetailModalTest(updated);
      } else {
        await createMockTest(input);
      }
      await refreshTests();
      notifyMockTestsUpdated();
      triggerToast(editingTest ? "Đã cập nhật đề thi." : "Đã tạo đề thi.");
      setShowCreateTestModal(false);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể lưu đề thi.");
    }
  };

  const handleConfirmDeleteTest = async () => {
    if (!deleteConfirmTest) return;
    try {
      await deleteMockTest(deleteConfirmTest.id);
      await refreshTests();
      notifyMockTestsUpdated();
      triggerToast(`Đã xóa đề thi "${deleteConfirmTest.title}".`);
      setDeleteConfirmTest(null);
    } catch (error) {
      triggerToast(error instanceof Error ? error.message : "Không thể xóa đề thi.");
    }
  };

  const handleExportCsv = () => {
    const headers = ["ID", "Tên đề thi", "Bộ sưu tập", "Điểm TB", "Trạng thái"];
    const rows = allTests.map((t) => [
      t.id,
      `"${t.title.replace(/"/g, '""')}"`,
      `"${resolveCollectionName(t.volId).replace(/"/g, '""')}"`,
      t.avgScore || t.score ? roundToeicScoreTo5(t.avgScore ?? t.score ?? 0) : 0,
      `"${t.status}"`,
    ]);
    const csvContent =
      "data:text/csv;charset=utf-8,\uFEFF" +
      [headers.join(","), ...rows.map((r) => r.join(","))].join("\n");
    const encodedUri = encodeURI(csvContent);
    const link = document.createElement("a");
    link.setAttribute("href", encodedUri);
    link.setAttribute("download", `toeic_mock_tests_${new Date().toISOString().slice(0, 10)}.csv`);
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
  };

  return (
    <div className="w-full min-w-0 space-y-6">
      {toastMessage && (
        <div role="status" className="fixed right-6 top-6 z-[100] rounded-xl bg-slate-900 px-4 py-3 text-sm font-semibold text-white shadow-lg">
          {toastMessage}
        </div>
      )}

      <MockTestHeader
        activeMainTab={activeMainTab}
        setActiveMainTab={setActiveMainTab}
        selectedVol={selectedVol}
        setSelectedVol={setSelectedVol}
        searchQuery={searchQuery}
        setSearchQuery={setSearchQuery}
        filterDifficulty={filterDifficulty}
        setFilterDifficulty={setFilterDifficulty}
        viewMode={viewMode}
        setViewMode={setViewMode}
        totalCount={allTests.length}
        collections={collections}
        onOpenImportModal={() => {
          setEditingSevenPartTest(null);
          setEditingSevenPartQuestions([]);
          setShowImportModal(true);
        }}
        onOpenComposeModal={() => {
          setComposeInitialTestId(null);
          setShowComposeModal(true);
        }}
        onExportCsv={handleExportCsv}
      />

      {activeMainTab === "tests" && (
        <>
          {testLoadError && (
            <div role="alert" className="flex items-center justify-between gap-4 rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
              <span>{testLoadError}</span>
              <button type="button" onClick={() => void refreshTests()} className="font-bold underline">
                Thử lại
              </button>
            </div>
          )}
          {isLoadingTests && currentTests.length === 0 ? (
            <div className="rounded-3xl border border-slate-200 bg-white p-12 text-center text-sm text-slate-500">
              Đang tải danh sách đề thi...
            </div>
          ) : (
            <MockTestCardGrid
              tests={filteredCurrentTests}
              collections={collections}
              viewMode={viewMode}
              onEditTest={handleOpenEditTest}
              onConfirmDeleteTest={setDeleteConfirmTest}
              onOpenDetail={handleOpenDetail}
              onOpenAudit={handleOpenAudit}
              onOpenCompose={(t) => {
                setComposeInitialTestId(t.id);
                setShowComposeModal(true);
              }}
              onToggleStatus={handleToggleTestStatus}
            />
          )}
        </>
      )}

      {activeMainTab === "submissions" && (
        <MockTestSubmissionsView
          tests={allTests}
          collections={collections}
          scoringConfig={scoringConfig}
          triggerToast={triggerToast}
          onSubmissionsChanged={() => {
            void refreshTests();
            notifyMockTestsUpdated();
          }}
        />
      )}

      {activeMainTab === "score_conversion" && (
        <MockTestScoreConversionView
          initialConfig={scoringConfig}
          triggerToast={triggerToast}
          onConfigSaved={(savedCfg) => {
            setScoringConfig(savedCfg);
            notifyMockTestsUpdated();
          }}
        />
      )}

      {activeMainTab === "collections" && (
        <MockTestCollectionsView
          collections={collections}
          triggerToast={triggerToast}
          onCollectionsChanged={async () => {
            await refreshTests();
            notifyMockTestsUpdated();
          }}
          onNavigateToTests={(volId) => {
            setSelectedVol(volId);
            setActiveMainTab("tests");
          }}
        />
      )}

      {/* Modal Chi tiết đề thi (giống Reading) */}
      {detailModalTest && (
        <MockTestDetailModal
          test={detailModalTest}
          questions={detailQuestions}
          collectionName={resolveCollectionName(detailModalTest.volId)}
          onClose={() => setDetailModalTest(null)}
          onOpenAudit={(t) => void handleOpenAudit(t)}
          onEditTest={(t) => handleOpenEditTest(t)}
          onOpenReplaceSevenParts={handleOpenReplaceSevenParts}
        />
      )}

      {/* Màn hình Kiểm duyệt toàn bộ đề thi (giống Reading) */}
      {auditTest && (
        <MockTestAuditWorkspace
          test={auditTest}
          questions={auditQuestions}
          collectionName={resolveCollectionName(auditTest.volId)}
          onClose={() => setAuditTest(null)}
          onEditTest={(t) => handleOpenEditTest(t)}
          onToggleStatus={(t) => handleToggleTestStatus(t)}
          triggerToast={triggerToast}
        />
      )}

      {deleteConfirmTest && (
        <MockTestDeleteModal
          test={deleteConfirmTest}
          collectionName={resolveCollectionName(deleteConfirmTest.volId)}
          onClose={() => setDeleteConfirmTest(null)}
          onConfirmDelete={handleConfirmDeleteTest}
        />
      )}

      {showCreateTestModal && (
        <MockTestCreateModal
          editingTest={editingTest}
          collections={collections}
          testFormTitle={testFormTitle}
          setTestFormTitle={setTestFormTitle}
          testFormVolId={testFormVolId}
          setTestFormVolId={setTestFormVolId}
          testFormDifficulty={testFormDifficulty}
          setTestFormDifficulty={setTestFormDifficulty}
          testFormDescription={testFormDescription}
          setTestFormDescription={setTestFormDescription}
          testFormDuration={testFormDuration}
          setTestFormDuration={setTestFormDuration}
          testFormStatus={testFormStatus}
          setTestFormStatus={setTestFormStatus}
          onOpenReplaceSevenParts={(test) => void handleOpenReplaceSevenParts(test)}
          onSaveTest={handleSaveTest}
          onClose={() => setShowCreateTestModal(false)}
        />
      )}

      <MockTestBulkImportModal
        isOpen={showImportModal}
        onClose={() => {
          setShowImportModal(false);
          setEditingSevenPartTest(null);
          setEditingSevenPartQuestions([]);
        }}
        defaultVolId={selectedVol === "all" ? (collections[0]?.id || "vol1") : selectedVol}
        collections={collections}
        initialEditTest={editingSevenPartTest}
        initialQuestions={editingSevenPartQuestions}
        triggerToast={triggerToast}
        onImportSuccess={async () => {
          await refreshTests();
          notifyMockTestsUpdated();
        }}
      />

      <MockTestComposeWizardModal
        isOpen={showComposeModal}
        initialTestId={composeInitialTestId}
        collections={collections}
        onClose={() => {
          setShowComposeModal(false);
          setComposeInitialTestId(null);
        }}
        onSaved={(msg) => {
          triggerToast(msg);
          void refreshTests();
          notifyMockTestsUpdated();
        }}
      />
    </div>
  );
}
