package bg.laptops.tracker.config;

import java.util.List;

/** Списък с поддържаните магазини (пренесен от оригиналния Python проект). */
public final class ShopCatalog {

    private ShopCatalog() {
    }

    public static List<ShopDefinition> defaults() {
        return List.of(
                new ShopDefinition("ardes", "Ardes", "https://ardes.bg/laptopi/laptopi",
                        "/product/", 12, true),
                new ShopDefinition("laptopbg", "Laptop.bg", "https://laptop.bg/laptops-all",
                        "/product/", 12, true),
                new ShopDefinition("technomarket", "Technomarket",
                        "https://www.technomarket.bg/produkti/laptopi",
                        "/laptopi/[^/?#]+-\\d{6,}", 12, true),
                new ShopDefinition("technopolis", "Technopolis",
                        "https://www.technopolis.bg/bg/Kompyutri-i-periferiya/Laptopi/filtar/"
                                + "razmer-na-ekrana-v-inch,DISPLAYSIZEINCH:14-0--,14.0%20%22/c/P11010101",
                        "/p/\\d+", 6, true),
                new ShopDefinition("ozone", "Ozone",
                        "https://www.ozone.bg/laptopi-monitori-i-kompyutri/laptopi/",
                        "/product/", 12, true),
                new ShopDefinition("pic", "PIC.bg", "https://www.pic.bg/laptopi/c/1",
                        "\\d{5,}", 12, true),
                // Flip.bg продава РЕНОВИРАНИ устройства (предимно Apple); адресите на продуктите са
                // /bg/magazin/<марка>/laptopi-.../<номер>/
                new ShopDefinition("flip", "Flip.bg (реновирани)", "https://flip.bg/laptop/",
                        "/magazin/[^/]+/laptopi-", 6, true));
    }
}
