export interface SavedAccount {
  email: string;
  password: string;
}

const STORAGE_KEY = 'smart_travel_saved_accounts';
const DEMO_EMAILS = new Set([
  'admin@smarttravel.com',
  'vendor@smarttravel.com',
  'user@smarttravel.com',
]);

export const getSavedAccounts = (): SavedAccount[] => {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      // Tài khoản mẫu phục vụ kiểm thử nhanh
      return [
        { email: 'admin@smarttravel.com', password: '12345678' },
        { email: 'vendor@smarttravel.com', password: '12345678' },
        { email: 'user@smarttravel.com', password: '12345678' },
      ];
    }
    const parsed: SavedAccount[] = JSON.parse(raw);
    return parsed.map((acc) => {
      const lower = (acc.email || '').toLowerCase();
      if (DEMO_EMAILS.has(lower)) {
        return { email: acc.email, password: '12345678' };
      }
      // P2-03: Không lưu/đọc mật khẩu plaintext của tài khoản người dùng thật trong localStorage
      return { email: acc.email, password: '' };
    });
  } catch (e) {
    return [];
  }
};

export const saveAccount = (email: string, _password: string) => {
  if (!email) return;
  try {
    const accounts = getSavedAccounts();
    const lower = email.toLowerCase();
    const storedPassword = DEMO_EMAILS.has(lower) ? '12345678' : '';
    const existingIndex = accounts.findIndex((acc) => acc.email.toLowerCase() === lower);
    if (existingIndex >= 0) {
      accounts[existingIndex].password = storedPassword;
    } else {
      accounts.unshift({ email, password: storedPassword });
    }
    localStorage.setItem(STORAGE_KEY, JSON.stringify(accounts));
  } catch (e) {
    console.error('Failed to save account', e);
  }
};

export const removeSavedAccount = (email: string): SavedAccount[] => {
  try {
    const accounts = getSavedAccounts().filter((acc) => acc.email.toLowerCase() !== email.toLowerCase());
    localStorage.setItem(STORAGE_KEY, JSON.stringify(accounts));
    return accounts;
  } catch (e) {
    return [];
  }
};
