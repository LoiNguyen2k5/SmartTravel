import React, { useEffect, useState } from 'react';
import {
  HeadphonesIcon,
  Mail,
  Phone,
  Search,
  RefreshCw,
  Send,
  CheckCircle2,
  Clock,
  MessageSquare,
} from 'lucide-react';
import { contactService, ContactMessageItem } from '../../services/contactService';

export const ContactManagementPage: React.FC = () => {
  const [messages, setMessages] = useState<ContactMessageItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'NEW' | 'REPLIED'>('ALL');
  const [searchTerm, setSearchTerm] = useState('');
  const [selected, setSelected] = useState<ContactMessageItem | null>(null);
  const [replyText, setReplyText] = useState('');
  const [sending, setSending] = useState(false);

  const fetchMessages = async () => {
    try {
      setLoading(true);
      const res = await contactService.getAdminMessages();
      if (res.data) {
        setMessages(res.data);
      }
    } catch (err) {
      console.error('Lỗi tải tin nhắn CSKH:', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void fetchMessages();
  }, []);

  const handleSendReply = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selected || !replyText.trim() || sending) return;
    setSending(true);
    try {
      const res = await contactService.replyMessage(selected.id, replyText.trim());
      if (res.data) {
        setMessages((prev) => prev.map((m) => (m.id === selected.id ? res.data : m)));
        setSelected(res.data);
        setReplyText('');
        window.dispatchEvent(new Event('smarttravel_admin_alerts_updated'));
        alert(`Đã gửi email phản hồi chính thức tới ${selected.email}!`);
      }
    } catch (err: any) {
      alert(err?.response?.data?.message || 'Không thể gửi phản hồi lúc này.');
    } finally {
      setSending(false);
    }
  };

  const filtered = messages.filter((m) => {
    const matchesStatus = statusFilter === 'ALL' || m.status === statusFilter;
    const q = searchTerm.trim().toLowerCase();
    const matchesSearch =
      !q ||
      m.fullName?.toLowerCase().includes(q) ||
      m.email?.toLowerCase().includes(q) ||
      m.subject?.toLowerCase().includes(q) ||
      m.message?.toLowerCase().includes(q);
    return matchesStatus && matchesSearch;
  });

  const countNew = messages.filter((m) => m.status === 'NEW').length;
  const countReplied = messages.filter((m) => m.status === 'REPLIED').length;

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div>
          <h1 className="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight flex items-center gap-2.5">
            <HeadphonesIcon className="h-8 w-8 text-sky-600" />
            Quản Lý Yêu Cầu CSKH & Phản Hồi Email
          </h1>
          <p className="mt-1 text-sm text-slate-500">
            Tiếp nhận tin nhắn từ trang Liên hệ lưu trong MySQL và gửi email phản hồi trực tiếp tới khách hàng
          </p>
        </div>
        <button
          onClick={fetchMessages}
          disabled={loading}
          className="inline-flex items-center gap-2 px-4 py-2 bg-white border border-slate-200 hover:bg-slate-50 text-slate-700 text-sm font-semibold rounded-xl shadow-sm transition disabled:opacity-50 cursor-pointer"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin text-sky-600' : ''}`} />
          Làm mới
        </button>
      </div>

      {/* Filter Tabs + Search */}
      <div className="flex flex-col sm:flex-row gap-3 items-stretch sm:items-center justify-between bg-white p-4 rounded-2xl border border-slate-200 shadow-sm">
        <div className="flex flex-wrap gap-2">
          {[
            { id: 'ALL', label: `Tất cả (${messages.length})` },
            { id: 'NEW', label: `Chờ phản hồi (${countNew})` },
            { id: 'REPLIED', label: `Đã phản hồi (${countReplied})` },
          ].map((t) => (
            <button
              key={t.id}
              onClick={() => setStatusFilter(t.id as any)}
              className={`px-3.5 py-2 rounded-xl text-xs font-bold transition cursor-pointer ${
                statusFilter === t.id
                  ? 'bg-[#0B3B49] text-white shadow-sm'
                  : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
              }`}
            >
              {t.label}
            </button>
          ))}
        </div>

        <div className="relative sm:w-72">
          <Search className="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-slate-400" />
          <input
            type="text"
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
            placeholder="Tìm theo tên, email, chủ đề..."
            className="w-full pl-10 pr-4 py-2 text-xs bg-slate-50 border border-slate-200 rounded-xl focus:outline-none focus:border-sky-500"
          />
        </div>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-5 gap-6">
        {/* Left List */}
        <div className="lg:col-span-2 rounded-2xl border border-slate-200 bg-white overflow-hidden shadow-sm">
          {loading ? (
            <div className="py-12 text-center text-xs text-slate-500">
              <RefreshCw className="h-6 w-6 animate-spin mx-auto text-sky-600 mb-2" />
              Đang tải danh sách yêu cầu CSKH...
            </div>
          ) : filtered.length === 0 ? (
            <div className="py-12 text-center text-xs text-slate-500">
              Chưa có yêu cầu hỗ trợ nào trong mục này.
            </div>
          ) : (
            <div className="divide-y divide-slate-100 max-h-[620px] overflow-y-auto">
              {filtered.map((item) => {
                const isSelected = selected?.id === item.id;
                const isNew = item.status === 'NEW';
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => {
                      setSelected(item);
                      setReplyText('');
                    }}
                    className={`w-full text-left p-4 transition cursor-pointer ${
                      isSelected ? 'bg-sky-50 border-l-4 border-sky-600' : 'hover:bg-slate-50'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2 mb-1">
                      <span className="font-bold text-xs text-slate-900 truncate">{item.fullName}</span>
                      <span
                        className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-bold shrink-0 ${
                          isNew ? 'bg-amber-100 text-amber-800' : 'bg-emerald-100 text-emerald-700'
                        }`}
                      >
                        {isNew ? <Clock className="h-3 w-3" /> : <CheckCircle2 className="h-3 w-3" />}
                        {isNew ? 'Chờ phản hồi' : 'Đã phản hồi'}
                      </span>
                    </div>
                    <div className="text-xs font-semibold text-sky-800 truncate">{item.subject}</div>
                    <p className="text-[11px] text-slate-500 line-clamp-2 mt-1">{item.message}</p>
                    <div className="text-[10px] text-slate-400 mt-1.5">
                      {item.createdAt ? new Date(item.createdAt).toLocaleString('vi-VN') : ''}
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </div>

        {/* Right Detail & Reply */}
        <div className="lg:col-span-3 rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          {!selected ? (
            <div className="h-full min-h-[320px] flex flex-col items-center justify-center text-slate-400 text-xs space-y-2">
              <MessageSquare className="h-10 w-10 text-slate-300" />
              <p>Chọn một yêu cầu bên trái để xem chi tiết và gửi phản hồi email thật cho khách hàng.</p>
            </div>
          ) : (
            <div className="space-y-5">
              <div className="border-b border-slate-100 pb-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h2 className="text-lg font-extrabold text-slate-900">{selected.subject}</h2>
                  <span
                    className={`px-2.5 py-1 rounded-full text-xs font-bold ${
                      selected.status === 'NEW'
                        ? 'bg-amber-100 text-amber-800'
                        : 'bg-emerald-100 text-emerald-700'
                    }`}
                  >
                    {selected.status === 'NEW' ? 'Chờ phản hồi' : 'Đã phản hồi qua Email'}
                  </span>
                </div>
                <div className="mt-2 flex flex-wrap gap-4 text-xs text-slate-600">
                  <span className="font-bold text-slate-900">{selected.fullName}</span>
                  <span className="inline-flex items-center gap-1">
                    <Mail className="h-3.5 w-3.5 text-sky-600" /> {selected.email}
                  </span>
                  {selected.phone && (
                    <span className="inline-flex items-center gap-1">
                      <Phone className="h-3.5 w-3.5 text-emerald-600" /> {selected.phone}
                    </span>
                  )}
                </div>
              </div>

              <div className="rounded-2xl bg-slate-50 border border-slate-200 p-4 space-y-1.5">
                <div className="text-[11px] font-bold uppercase text-slate-500">Nội dung khách hàng gửi:</div>
                <p className="text-sm text-slate-800 whitespace-pre-line leading-relaxed">{selected.message}</p>
              </div>

              {selected.adminReply && (
                <div className="rounded-2xl bg-emerald-50 border border-emerald-200 p-4 space-y-1.5">
                  <div className="flex items-center justify-between text-[11px] font-bold text-emerald-800">
                    <span>Phản hồi chính thức đã gửi ({selected.repliedBy || 'Admin'}):</span>
                    <span>{selected.repliedAt ? new Date(selected.repliedAt).toLocaleString('vi-VN') : ''}</span>
                  </div>
                  <p className="text-xs text-slate-800 whitespace-pre-line leading-relaxed">{selected.adminReply}</p>
                </div>
              )}

              <form onSubmit={handleSendReply} className="space-y-3 pt-2 border-t border-slate-100">
                <label className="block text-xs font-bold text-slate-700">
                  {selected.adminReply ? 'Gửi bổ sung phản hồi qua Email:' : 'Soạn phản hồi CSKH (sẽ gửi Email thật tới khách hàng):'}
                </label>
                <textarea
                  rows={4}
                  required
                  value={replyText}
                  onChange={(e) => setReplyText(e.target.value)}
                  placeholder={`Kính chào ${selected.fullName}, cảm ơn Quý khách đã liên hệ Smart Travel...`}
                  className="w-full rounded-xl border border-slate-300 p-3 text-xs leading-relaxed focus:border-sky-500 focus:outline-none"
                />
                <div className="flex justify-end">
                  <button
                    type="submit"
                    disabled={sending || !replyText.trim()}
                    className="inline-flex items-center gap-2 rounded-xl bg-[#0B3B49] hover:bg-[#0F5264] px-5 py-2.5 text-xs font-bold text-white shadow-sm transition disabled:opacity-50 cursor-pointer"
                  >
                    <Send className="h-3.5 w-3.5" />
                    {sending ? 'Đang gửi email...' : 'Gửi Email Phản Hồi'}
                  </button>
                </div>
              </form>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
