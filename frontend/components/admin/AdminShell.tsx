"use client";

import { useEffect, useState, type ReactNode } from "react";

import { AdminHeader } from "@/components/admin/AdminHeader";
import { AdminSidebar } from "@/components/admin/AdminSidebar";
import { StudentChatBubble } from "@/components/layout/StudentChatBubble";

export function AdminShell({ children }: { children: ReactNode }) {
  const [sidebarOpen, setSidebarOpen] = useState(false);

  useEffect(() => {
    // Không gian quản trị (Admin) luôn giữ giao diện sáng chuẩn, không bị ảnh hưởng bởi chế độ tối
    document.documentElement.classList.remove("dark");
  }, []);

  return (
    <div className="min-h-screen w-full overflow-x-clip bg-[#f8fafc]">
      <AdminHeader onMenuClick={() => setSidebarOpen(true)} />
      <div className="flex min-h-[calc(100vh-4rem)] w-full min-w-0 md:min-h-[calc(100vh-76px)]">
        <AdminSidebar isOpen={sidebarOpen} onClose={() => setSidebarOpen(false)} />
        <main className="min-w-0 flex-1 overflow-x-clip p-3.5 sm:p-5 lg:p-6 xl:p-7 2xl:p-8 lg:ml-64 xl:ml-72">
          <div className="w-full min-w-0">
            {children}
          </div>
        </main>
      </div>
      <StudentChatBubble />
    </div>
  );
}
