import java.io.*;
import java.util.*;

// Программа сжатия и восстановления файлов методом Хаффмана.
// Использование:
// java Huffman -c <входной файл> <выходной файл> (сжатие)
// java Huffman -d <входной файл> <выходной файл> (распаковка)

public class Huffman {

    // Узел дерева Хаффмана
    static class Node implements Comparable<Node> {
        byte b;
        int freq;
        Node left, right;

        Node(byte b, int freq) {
            this.b = b;
            this.freq = freq;
        }

        Node(int freq, Node left, Node right) {
            this.freq = freq;
            this.left = left;
            this.right = right;
        }

        boolean isLeaf() {
            return left == null && right == null;
        }

        // Обязательная реализация метода интерфейса comparable
        public int compareTo(Node o) {
            return this.freq - o.freq;
        }
    }

    // Построение дерева по частотам
    static Node buildTree(Map<Byte, Integer> freqMap) {
        PriorityQueue<Node> pq = new PriorityQueue<>();
        for (Map.Entry<Byte, Integer> e : freqMap.entrySet())
            pq.add(new Node(e.getKey(), e.getValue())); // Cтроим список с приоритетом узлов
        while (pq.size() > 1) {
            Node l = pq.poll();
            Node r = pq.poll();
            pq.add(new Node(l.freq + r.freq, l, r)); // Берём 2 узла с наименьшими частотами и слепляем их в один
                                                     // (который запоминает их как своих дедей)
        }
        return pq.poll(); // Возвращаем полученный корень дерева
    }

    // Генерация кодов (символ -> строка битов)
    static void genCodes(Node node, String code, Map<Byte, String> map) {
        // Просто идём рекурентно по дереву, записывая, куда мы поворачивали
        if (node.isLeaf()) {
            map.put(node.b, code);
        } else {
            genCodes(node.left, code + "0", map);
            genCodes(node.right, code + "1", map);
        }
    }

    // ========== СЖАТИЕ ==========
    static void compress(String inFile, String outFile) throws IOException {
        /*
         * byte[] data - список всех прочитанный байтов
         * Map<Byte, Integer> freq - словарь {байт: частота байта}
         * Map<Byte, String> codes - словарь {байт: Хаффман-код байта}
         */

        // Читаем весь файл
        byte[] data = new FileInputStream(inFile).readAllBytes();
        if (data.length == 0) {
            throw new IOException("Файл пуст");
        }
        // Считаем частоты
        Map<Byte, Integer> freq = new HashMap<>();
        for (byte b : data) {
            // Если byte - новый, то freq = 1. Если нет, то freq++
            freq.put(b, freq.getOrDefault(b, 0) + 1);
        }
        // Строим дерево и коды
        Node root = buildTree(freq);
        Map<Byte, String> codes = new HashMap<>();
        if (root.isLeaf()) {
            codes.put(root.b, "0");
        } else {
            genCodes(root, "", codes);
        }

        // Записываем сжатый файл
        try (DataOutputStream dos = new DataOutputStream(new FileOutputStream(outFile))) {
            // 1) Сигнатура "HIFF" в ASCII
            dos.writeInt(0x48494646);
            // 2) Количество уникальных байтов
            dos.writeInt(freq.size());
            // 3) Словарь {байт: Хаффман-код байта}
            for (Map.Entry<Byte, Integer> e : freq.entrySet()) {
                dos.writeByte(e.getKey());
                dos.writeInt(e.getValue());
            }
            // 4) Общее число бит сжатых данных
            long totalBits = 0;
            for (byte b : data) {
                totalBits += codes.get(b).length();
            }
            dos.writeLong(totalBits);
            // 5) Битовый поток (байты из data, заменнные кодами Хаффмана) 01010101|00110000
            int buf = 0, bits = 0;
            for (byte b : data) {
                String code = codes.get(b); // Получаем код, соответствующий байту
                for (char ch : code.toCharArray()) {
                    buf = (buf << 1) | (ch == '1' ? 1 : 0); // Записываем коды в буффер, при его наолнении записываем
                                                            // полученный байт в файл
                    bits++;
                    if (bits == 8) {
                        dos.writeByte(buf); // Байт собрался, записываем
                        buf = 0;
                        bits = 0;
                    }
                }
            }
            if (bits > 0) {
                // Обработка остатка битов (нужно дополнить их справа до байта)
                // Это не страшно, т.к. мы ранее записали общее число битов, дополнение нулями
                // мы просто не будем читать
                buf <<= (8 - bits);
                dos.writeByte(buf);
            }
        }
    }

    // ========== РАСПАКОВКА ==========
    static void decompress(String inFile, String outFile) throws IOException {
        try (DataInputStream dis = new DataInputStream(new FileInputStream(inFile))) {
            // Проверка сигнатуры
            if (dis.readInt() != 0x48494646)
                throw new IOException("Не Huffman файл");

            // Читаем словарь
            int dictSize = dis.readInt();
            Map<Byte, Integer> freq = new HashMap<>();
            for (int i = 0; i < dictSize; i++) {
                byte b = dis.readByte();
                int f = dis.readInt();
                freq.put(b, f);
            }
            long totalBits = dis.readLong();

            // Восстанавливаем дерево
            Node root = buildTree(freq);

            // Особый случай: дерево из одного листа
            if (root.isLeaf()) {
                byte onlyByte = root.b;
                int count = freq.get(onlyByte); // количество повторений
                byte[] data = new byte[count];
                Arrays.fill(data, onlyByte); // заполняем массив одинаковыми байтами
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    fos.write(data);
                }
                return;
            }

            // Читаем битовый поток (записанные коды Хаффмана)
            ByteArrayOutputStream out = new ByteArrayOutputStream(); // Временный буфер для распакованных байт (в теории
                                                                     // может переполниться)
            Node cur = root; // Node для обхода по дереву
            long readBits = 0; // Обшее число прочитанных битов
            int currentByte = 0; // Прочитанный на данный момент байт
            int bitsLeft = 0; // Показывает оставшееся непрочитанных битов в байте (нужно для
                              // последовательного извлечения битов и своевременной подгрузки нового байта)

            while (readBits < totalBits) {
                if (bitsLeft == 0) {
                    currentByte = dis.readUnsignedByte();
                    bitsLeft = 8;
                }
                int bit = (currentByte >> (bitsLeft - 1)) & 1;
                bitsLeft--;
                readBits++;
                cur = (bit == 0) ? cur.left : cur.right;
                if (cur.isLeaf()) {
                    // Полностью собрали код Хаффмана. Можно записать соответствующий символ
                    out.write(cur.b);
                    cur = root;
                }
            }
            // Запись результата
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(out.toByteArray());
            }
        }
    }

    public static void main(String[] args) {
        if (args.length != 3) {
            System.out.println("""
                        Использование:  java Huffman -c <вход> <выход> (сжатие)
                                        java Huffman -d <вход> <выход> (распаковка)
                    """);
            return;
        }
        try {
            if (args[0].equals("-c"))
                compress(args[1], args[2]);
            else if (args[0].equals("-d"))
                decompress(args[1], args[2]);
            else
                throw new IllegalArgumentException("Неверный режим");
            System.out.println("Готово.");
        } catch (Exception e) {
            System.err.println("Ошибка: " + e.getMessage());
        }
    }
}