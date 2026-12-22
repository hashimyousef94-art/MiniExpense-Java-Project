import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.List;
import java.util.*;

/*
 * اسم الطالب : ..............................
 * الرقم الجامعي: ..............................
 * المادة / الدكتورة: ..............................
 *
 * مشروع: مدير المصروفات الشخصية (نسخة مبسّطة)
 * الوصف : برنامج سطح مكتب (Java Swing) في ملف واحد وبدون مكتبات خارجية.
 * الفكرة: إدخال سريع بجملة طبيعية يُفكَّك تلقائيًا إلى (مبلغ + تصنيف + ملاحظة + تاريخ):
 *         "15 طعام غداء الجامعة"  |  "+500 راتب"  |  "8 مواصلات أمس"
 * الميزات: جدول العمليات، ملخص الرصيد والدخل والمصروف الشهري، رسم دائري لتوزيع المصاريف،
 *          سقف شهري مع شريط تقدّم، تخمين التصنيف من كلمات مفتاحية، حفظ تلقائي في ملف نصي.
 * التشغيل: java MiniExpense.java   (يحتاج Java 17 أو أحدث)
 */
public class MiniExpense extends JFrame {
    record Tx(LocalDate date, boolean income, String cat, double amount, String note) {}

    static final Path FILE = Path.of(System.getProperty("user.home"), ".mini-expense.tsv");
    static final String[] CATS = {"طعام", "مواصلات", "فواتير", "دراسة", "ترفيه", "تسوق", "صحة", "مطاعم", "أخرى"};
    // كلمات مفتاحية لتخمين التصنيف إن لم تكتبه
    static final String[] WORDS = {"غداء:طعام", "عشاء:طعام", "فطور:طعام", "بقالة:طعام", "خضار:طعام", "تكسي:مواصلات",
            "بنزين:مواصلات", "باص:مواصلات", "كهرباء:فواتير", "ماء:فواتير", "نت:فواتير", "جامعة:دراسة", "كتاب:دراسة",
            "سينما:ترفيه", "ملابس:تسوق", "دواء:صحة", "صيدلية:صحة", "قهوة:مطاعم", "مطعم:مطاعم", "ستاربكس:مطاعم"};
    static final Color[] COLORS = {new Color(0x1565C0), new Color(0xEF6C00), new Color(0x2E7D32), new Color(0x6A1B9A),
            new Color(0xC62828), new Color(0x00838F), new Color(0xF9A825), new Color(0x4E342E), new Color(0x546E7A)};

    final List<Tx> txs = new ArrayList<>();
    final List<Tx> shown = new ArrayList<>();
    double budget = 0;
    final DefaultTableModel model = new DefaultTableModel(new String[]{"التاريخ", "النوع", "التصنيف", "المبلغ", "ملاحظة"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    final JTable table = new JTable(model);
    final JTextField input = new JTextField();
    final JLabel summary = new JLabel(" ", SwingConstants.CENTER);
    final JProgressBar bar = new JProgressBar(0, 100);
    final JPanel pie = new JPanel() {
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Map<String, Double> data = spendByCat();
            double total = data.values().stream().mapToDouble(Double::doubleValue).sum();
            g.setColor(Color.GRAY);
            g.drawString("توزيع مصاريف هذا الشهر", 10, 18);
            if (total <= 0) { g.drawString("لا توجد مصاريف بعد", getWidth() / 2 - 50, getHeight() / 2); return; }
            int size = Math.max(60, Math.min(getHeight() - 50, getWidth() / 2)), y = 30;
            double start = 90;
            int i = 0, ly = y + 10;
            for (Map.Entry<String, Double> e : data.entrySet()) {
                double ext = -360 * e.getValue() / total;
                g.setColor(COLORS[i % COLORS.length]);
                g.fill(new Arc2D.Double(10, y, size, size, start, ext, Arc2D.PIE));
                g.fillRect(size + 25, ly - 10, 11, 11);
                g.setColor(Color.DARK_GRAY);
                g.drawString(e.getKey() + "  " + Math.round(100 * e.getValue() / total) + "%", size + 42, ly);
                start += ext; i++; ly += 18;
            }
        }
    };

    MiniExpense() {
        super("مدير المصروفات المبسّط");
        load();
        input.setFont(input.getFont().deriveFont(17f));
        input.setToolTipText("مثال: 15 طعام غداء الجامعة   |   +500 راتب   |   8 مواصلات أمس");
        input.addActionListener(e -> add());
        JButton addBtn = new JButton("إضافة"), delBtn = new JButton("حذف المحدد"), budBtn = new JButton("تحديد سقف شهري");
        addBtn.addActionListener(e -> add());
        delBtn.addActionListener(e -> delete());
        budBtn.addActionListener(e -> setBudget());
        bar.setStringPainted(true);
        table.setRowHeight(24);

        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(input, BorderLayout.CENTER);
        row.add(addBtn, BorderLayout.LINE_END);
        JPanel north = new JPanel(new GridLayout(3, 1, 0, 6));
        north.add(new JLabel("اكتب العملية بجملة طبيعية: مبلغ + تصنيف + ملاحظة  (ابدأ بـ + للدخل، واكتب «أمس» لتاريخ الأمس)"));
        north.add(row);
        north.add(summary);
        north.setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));

        JPanel center = new JPanel(new GridLayout(1, 2, 8, 0));
        center.add(new JScrollPane(table));
        center.add(pie);
        center.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));

        JPanel south = new JPanel(new BorderLayout(8, 0));
        JPanel btns = new JPanel();
        btns.add(delBtn);
        btns.add(budBtn);
        south.add(bar, BorderLayout.CENTER);
        south.add(btns, BorderLayout.LINE_END);
        south.setBorder(BorderFactory.createEmptyBorder(6, 10, 10, 10));

        add(north, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
        applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        setSize(900, 560);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        refresh();
    }

    // ---------- المحلل: يفكّك الجملة إلى مبلغ وتصنيف وملاحظة وتاريخ ----------
    static String digits(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) b.append(c >= '٠' && c <= '٩' ? (char) ('0' + c - '٠') : c == '٫' || c == '،' ? '.' : c);
        return b.toString();
    }

    static String norm(String s) {
        s = s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي');
        return s.startsWith("ال") && s.length() > 3 ? s.substring(2) : s;
    }

    static Tx parse(String text) {
        LocalDate date = LocalDate.now();
        boolean income = false;
        Double amount = null;
        String cat = null;
        List<String> note = new ArrayList<>();
        for (String raw : digits(text.trim()).split("\\s+")) {
            String t = norm(raw);
            if (t.equals("امس") || t.equals("البارحه")) date = date.minusDays(1);
            else if (amount == null && raw.matches("[+-]?\\d+([.,]\\d+)?")) {
                income = raw.startsWith("+");
                amount = Double.parseDouble(raw.replace(',', '.').replaceAll("[+-]", ""));
            } else if (cat == null && Arrays.stream(CATS).anyMatch(c -> norm(c).equals(t))) {
                cat = Arrays.stream(CATS).filter(c -> norm(c).equals(t)).findFirst().get();
            } else note.add(raw);
        }
        if (amount == null || amount <= 0) throw new IllegalArgumentException("اكتب مبلغًا أكبر من صفر، مثال: 15 طعام غداء");
        if (cat == null) {
            cat = "أخرى";
            for (String w : note)
                for (String pair : WORDS) if (norm(pair.split(":")[0]).equals(norm(w))) cat = pair.split(":")[1];
        }
        return new Tx(date, income, income ? "دخل" : cat, amount, String.join(" ", note));
    }

    // ---------- الحفظ والتحميل ----------
    void load() {
        try {
            if (!Files.exists(FILE)) return;
            for (String line : Files.readAllLines(FILE)) {
                String[] p = line.split("\t", -1);
                if (p[0].equals("#budget")) budget = Double.parseDouble(p[1]);
                else if (p.length >= 5) txs.add(new Tx(LocalDate.parse(p[0]), p[1].equals("1"), p[2], Double.parseDouble(p[3]), p[4]));
            }
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(null, "تعذّر قراءة ملف البيانات: " + e.getMessage());
        }
    }

    void save() {
        List<String> lines = new ArrayList<>(List.of("#budget\t" + budget));
        for (Tx t : txs) lines.add(String.join("\t", t.date().toString(), t.income() ? "1" : "0", t.cat(),
                String.valueOf(t.amount()), t.note().replace('\t', ' ')));
        try { Files.write(FILE, lines); }
        catch (IOException e) { JOptionPane.showMessageDialog(this, "تعذّر الحفظ: " + e.getMessage()); }
    }

    // ---------- الإجراءات ----------
    void add() {
        try {
            txs.add(parse(input.getText()));
            input.setText("");
            save();
            refresh();
        } catch (IllegalArgumentException e) { JOptionPane.showMessageDialog(this, e.getMessage()); }
    }

    void delete() {
        int r = table.getSelectedRow();
        if (r < 0) { JOptionPane.showMessageDialog(this, "اختر عملية من الجدول أولًا."); return; }
        txs.remove(shown.get(r));
        save();
        refresh();
    }

    void setBudget() {
        String s = JOptionPane.showInputDialog(this, "السقف الشهري للمصروف (0 لإلغائه):", budget);
        if (s == null) return;
        try { budget = Math.max(0, Double.parseDouble(digits(s).trim())); save(); refresh(); }
        catch (NumberFormatException e) { JOptionPane.showMessageDialog(this, "رقم غير صحيح."); }
    }

    boolean thisMonth(Tx t) {
        LocalDate n = LocalDate.now();
        return t.date().getYear() == n.getYear() && t.date().getMonth() == n.getMonth();
    }

    Map<String, Double> spendByCat() {
        Map<String, Double> m = new TreeMap<>();
        for (Tx t : txs) if (!t.income() && thisMonth(t)) m.merge(t.cat(), t.amount(), Double::sum);
        return m;
    }

    void refresh() {
        shown.clear();
        shown.addAll(txs);
        shown.sort(Comparator.comparing(Tx::date).reversed());
        model.setRowCount(0);
        double balance = 0, in = 0, out = 0;
        for (Tx t : shown) model.addRow(new Object[]{t.date(), t.income() ? "دخل" : "مصروف", t.cat(), String.format(Locale.US, "%,.2f", t.amount()), t.note()});
        for (Tx t : txs) {
            balance += t.income() ? t.amount() : -t.amount();
            if (thisMonth(t)) { if (t.income()) in += t.amount(); else out += t.amount(); }
        }
        summary.setText(String.format(Locale.US, "الرصيد: %,.2f     |     دخل هذا الشهر: %,.2f     |     مصروف هذا الشهر: %,.2f", balance, in, out));
        double ratio = budget > 0 ? out / budget : 0;
        bar.setValue((int) Math.min(100, Math.round(ratio * 100)));
        bar.setForeground(ratio >= 1 ? Color.RED : ratio >= 0.8 ? Color.ORANGE : new Color(0x2E7D32));
        bar.setString(budget > 0 ? String.format(Locale.US, "صرفت %d%% من سقفك الشهري (%,.0f)", Math.round(ratio * 100), budget) : "حدّد سقفًا شهريًا لتظهر نسبة الصرف");
        pie.repaint();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new MiniExpense().setVisible(true));
    }
}

