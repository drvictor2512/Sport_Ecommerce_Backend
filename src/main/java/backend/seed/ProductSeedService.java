package backend.seed;

import backend.util.ActorValidation;
import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import backend.service.CatalogReferenceWrites;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class ProductSeedService {

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private CatalogReferenceWrites referenceWrites;

    public int seedProducts(String actor) {
        ActorValidation.requireActor(actor);

        List<Product> products = new ArrayList<>();

        List<Category> categories = categoryRepository.findAll();

        for (Category category : categories) {

            if (category.getSubCategories() == null) {
                continue;
            }

            for (SubCategory subCategory : category.getSubCategories()) {

                List<String> productNames = getProductNames(subCategory.getName());

                for (int i = 0; i < productNames.size(); i++) {

                    String productName = productNames.get(i);

                    Product product = Product.builder()
                            .subCategoryId(subCategory.getId())
                            .name(productName)
                            .description(
                                    "Sản phẩm " + productName
                                            + " chất lượng cao, phù hợp cho tập luyện và thi đấu."
                            )
                            .brand(getBrand(productName))
                            .price(getPrice(i))
                            .stockQuantity(10 + i * 5)

                            // Mỗi sản phẩm có 3 ảnh
                            .imageUrls(getImageUrls(productName))

                            .status(ProductStatus.ACTIVE)
                            .createdAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                            .updatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                            .build();

                    products.add(product);
                }
            }
        }

        // Dev seed must not bypass the same reference fence used by normal ADMIN writes.
        for (Product product : products) referenceWrites.saveProduct(product, false, actor);

        return products.size();
    }

    // =========================================================
    // Tạo 3 URL ảnh cho mỗi sản phẩm
    // =========================================================

    private List<String> getImageUrls(String productName) {

        return switch (productName) {

            case "Nike Flight" -> List.of(
                    "https://static.nike.com/a/images/f_auto/dpr_1.0%2Ccs_srgb/h_2560%2Cc_limit/e98edfd1-6526-49f8-a9c4-3c8c3d84d7aa/nike-flight-ball.jpg",
                    "https://static.nike.com/a/images/f_auto/dpr_1.0%2Ccs_srgb/h_1352%2Cc_limit/97a928b3-edbf-4298-9c64-e808df3c294e/nike-flight-ball.jpg",
                    "https://static.nike.com/a/images/f_auto/dpr_1.0%2Ccs_srgb/h_1352%2Cc_limit/ec82f18d-acc2-4d71-9c49-3a01524a88d1/nike-flight-ball.jpg"
            );

            case "Adidas UCL League" -> List.of(
                    "https://assets.adidas.com/images/w_500%2Cf_auto%2Cq_auto/eaba52c4438444f09ac8294f9e593f48_9366/Bong_UCL_League_25-26_League_Stage_trang_JP1540_01_00_standard.jpg",
                    "https://assets.adidas.com/images/h_2000%2Cf_auto%2Cq_auto%2Cfl_lossy%2Cc_fill%2Cg_auto/eaba52c4438444f09ac8294f9e593f48_9366/Bong_UCL_League_25-26_League_Stage_trang_JP1540_01_00_standard.jpg",
                    "https://assets.adidas.com/images/w_500%2Cf_auto%2Cq_auto/0d2a7b21b50d4b6a8b244adda0847cb5_9366/Bong_UCL_League_25-26_League_Stage_trang_JP1540_02_standard_hover.jpg"
            );

            case "Puma Orbita" -> List.of(
                    "https://images.puma.com/image/upload/f_auto%2Cq_auto%2Cw_600%2Cb_rgb%3AFAFAFA/global/084635/01/fnd/MEX/fmt/png",
                    "https://images.puma.com/image/upload/f_auto%2Cq_auto%2Cw_600%2Cb_rgb%3AFAFAFA/global/084635/01/bv/fnd/MEX/fmt/png",
                    "https://images.puma.com/image/upload/f_auto%2Cq_auto%2Cw_600%2Cb_rgb%3AFAFAFA/global/084635/01/dt01/fnd/MEX/fmt/png"
            );

            case "Molten F5G" -> List.of(
                    "https://imgs.search.brave.com/oQH8w_e2soEqTjf13HGRTDW8DeBXq7cnIZxDotyv1FU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9pLmVi/YXlpbWcuY29tL2lt/YWdlcy9nL3VXd0FB/T1N3Nmt4bTBEeFAv/cy1sNTAwLmpwZw",
                    "https://imgs.search.brave.com/Mx5QsFq_FDZER0kCxUHdN1dQrDKKTN5ygRAnrs80r1A/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9pLmVi/YXlpbWcuY29tL2lt/YWdlcy9nL2hMRUFB/T1N3T1RabTBEeE8v/cy1sMTYwMC5qcGc",
                    "https://imgs.search.brave.com/WCxEwh0iJKFJ57OVX2dfCEL-voB_plQZqUJiiGQGUAA/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9pLmVi/YXlpbWcuY29tL2lt/YWdlcy9nLzRoTUFB/T1N3dGpCbTBEeFEv/cy1sMTYwMC5qcGc"
            );

            case "Select Numero 10" -> List.of(
                    "https://www.select-sport.com/cdn/shop/files/18797172_110058_white-blue_Numero_10_v26_size5_main.jpg?v=1788344140&width=2048",
                    "https://www.select-sport.com/cdn/shop/files/18797171_110058_white-blue_Numero_10_v26_size5_back.jpg?v=1788344140&width=2048",
                    "https://www.select-sport.com/cdn/shop/files/18797173_110058_white-blue_Numero_10_v26_size5_right-side.jpg?v=1788344140&width=2048"
            );

            case "Adidas Predator Pro" -> List.of(
                    "https://assets.adidas.com/images/w_500%2Cf_auto%2Cq_auto/fc318ffe8bfb48fb9b90926ef3b075f9_9366/PREDATOR_GOALKEEPER_GLOVE_PRO_Blue_JY6296_21_model.jpg",
                    "https://assets.adidas.com/images/w_500%2Cf_auto%2Cq_auto/cf23830fc76b4861ab4f9f8c9033ea12_9366/PREDATOR_GOALKEEPER_GLOVE_PRO_Blue_JY6296_01_00_standard_hover.jpg",
                    "https://assets.adidas.com/images/h_2000%2Cf_auto%2Cq_auto%2Cfl_lossy%2Cc_fill%2Cg_auto/097912593f03449eaf5eaf8880c4f220_9366/PREDATOR_GOALKEEPER_GLOVE_PRO_Blue_JY6296_41_detail.jpg"
            );

            case "Nike Phantom Goalkeeper" -> List.of(
                    "https://static.nike.com/a/images/t_PDP_144_v1/f_auto%2Cq_auto%3Aeco%2Cu_9ddf04c7-2a9a-4d76-add1-d15af8f0263d%2Cc_scale%2Cfl_relative%2Cw_1.0%2Ch_1.0%2Cfl_layer_apply/6c62c08a-aa43-4f3c-89bd-fa38ad03e74e/NK%2BGK%2BPHANTOM%2BDYNAMIC%2BFIT%2BFA25.png",
                    "https://static.nike.com/a/images/t_PDP_144_v1/f_auto%2Cq_auto%3Aeco%2Cu_9ddf04c7-2a9a-4d76-add1-d15af8f0263d%2Cc_scale%2Cfl_relative%2Cw_1.0%2Ch_1.0%2Cfl_layer_apply/129e99e5-e09e-41ad-88d6-ebd6a4a34a17/NK%2BGK%2BPHANTOM%2BDYNAMIC%2BFIT%2BFA25.png",
                    "https://static.nike.com/a/images/t_web_pdp_535_v2/f_auto%2Cu_9ddf04c7-2a9a-4d76-add1-d15af8f0263d%2Cc_scale%2Cfl_relative%2Cw_1.0%2Ch_1.0%2Cfl_layer_apply/937069a8-743b-43b6-a24a-58df194e8a3a/NK%2BGK%2BPHANTOM%2BDYNAMIC%2BFIT%2BFA25.png"
            );

            case "Puma Future Ultimate" -> List.of(
                    "https://images.puma.com/image/upload/f_auto%2Cq_auto%2Cb_rgb%3Afafafa%2Cw_600%2Ch_600/global/042134/01/fnd/PNA/fmt/png/FUTURE-Ultimate-NC",
                    "https://images.puma.com/image/upload/f_auto%2Cq_auto%2Cb_rgb%3Afafafa%2Cw_600%2Ch_600/global/042134/01/bv/fnd/PNA/fmt/png/FUTURE-Ultimate-NC",
                    "https://images.puma.com/image/upload/f_auto%2Cq_auto%2Cb_rgb%3Afafafa%2Cw_600%2Ch_600/global/042134/01/dt01/fnd/PNA/fmt/png/FUTURE-Ultimate-NC"
            );

            case "Reusch Attrakt Gold" -> List.of(
                    "https://www.reusch.com/userdata/dcshop/images/thumb_3/5470955_4411_v.png",
                    "https://www.reusch.com/userdata/dcshop/images/thumb_3/5470955_4411_h.png",
                    "https://www.reusch.com/userdata/dcshop/images/thumb_3/5470955_4411_s.png"
            );

            case "Uhlsport Absolutgrip" -> List.of(
                    "https://imgs.search.brave.com/fVj_SR3zpCa9fe8VT2kXjDh2Oc6Y1bmqX9PthfxQTig/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/ODFRdmp1d1lhU0wu/anBn",
                    "https://imgs.search.brave.com/okaF-8HG6w85EPw2ae8Ndl29ryvHsY7GZ9YUekyisZ4/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/c29jY2VyZ2FyYWdl/LmNvbS9pbWFnZXMv/VC9QaWN0dXJlNC0y/MDkuanBn"
            );
            case "Nike Dri-FIT Football Jersey" -> List.of(
                    "https://m.media-amazon.com/images/I/51fBbKvjhFL._AC_.jpg",
                    "https://m.media-amazon.com/images/I/51NQwBMLhWL._AC_SX466_.jpg"
            );
            case "Adidas Tiro 24 Jersey" -> List.of(
                    "https://imgs.search.brave.com/hf--5vaDUmhkXwh-Tqn96_IMeUWI4-1tXnsaEXnzHRY/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9zaG9w/LnNwb3J0c2Jhc2Vt/ZW50LmNvbS9jZG4v/c2hvcC9maWxlcy8x/MDAyNjMwODdfQkxL/V18xXzEwMjR4MTAy/NEAyeC5wbmc_dj0x/NzA2ODk0Nzc5",
                    "https://imgs.search.brave.com/WxUnE3C_cyCrDXpYRQ1vkstzDcDYE-1mJi7la5C7VO4/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9hc3Nl/dHMuYWRpZGFzLmNv/bS9pbWFnZXMvd181/MDAsZl9hdXRvLHFf/YXV0by9kOTQ2NmVj/NWNhNTI0NTM1OWJh/NzRjYTlmOWVjMTAw/ZF85MzY2L1Rpcm9f/MjRfSmVyc2V5X0Js/YWNrX0lKNzY3Nl8w/MV9sYXlkb3duLmpw/Zw"
            );
            case "Puma TeamCUP Jersey" -> List.of(
                    "https://imgs.search.brave.com/sGVSQMaNy-RSPCkH-VJjKayfJPotXV3KH4fnql7nBS0/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9wcm9z/b2NjZXJ0ZWFtc3Rv/cmUuY29tL2Nkbi9z/aG9wL3Byb2R1Y3Rz/L1B1bWFfWU9VVEhf/MjAyM19UZWFtX0N1/cF9KZXJzZXlfUHVt/YV9XaGl0ZV9Gcm9u/dC5wbmc_dj0xNzAx/MTAyMjgzJndpZHRo/PTE5NDY",
                    "https://imgs.search.brave.com/jIxQAoHqVqinFOTnuhYc5WbdvNdTJbxjr-XJy1_Zyl8/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly90aGVz/b2NjZXJmYWN0b3J5/LmNvbS9jZG4vc2hv/cC9maWxlcy9QVU1B/LVRFQU1DVVBKRVJT/RVktTUVOUy1XSElU/RS1GUk9OVC5qcGc_/dj0xNzAzMDkwMTM1/JndpZHRoPTE5NDY"
            );
            case "Yonex Aerosensa 30" -> List.of(
                    "https://prokicksports.com/cdn/shop/products/aerosensa30a.jpg?v=1710822639",
                    "https://prokicksports.com/cdn/shop/products/aerosensa30.jpg?v=1710822639",
                    "https://atrsports.com/cdn/shop/products/e3ecdab2da2d5c73117b4a4c3d61c042.jpg"
            );
            case "Yonex Aerosensa 50" -> List.of(
                    "https://prokicksports.com/cdn/shop/files/images.jpg?v=1786088130",
                    "https://prokicksports.com/cdn/shop/files/images_1.jpg?v=1786088130",
                    "https://atrsports.com/cdn/shop/products/aerosensa50.jpg?v=1762441695"
            );
            case "Yonex Nanoflare 800" -> List.of(
                    "https://prokicksports.com/cdn/shop/files/Yonex_Nanoflare_800.jpg?v=1721731544",
                    "https://prokicksports.com/cdn/shop/files/Untitled_1500_x_1500_px_-_2024-06-29T173115.370.jpg",
                    "https://prokicksports.com/cdn/shop/files/Yonex_Nanoflare_800_1.jpg?v=1721732141"
            );
            case "Yonex Astrox 99" -> List.of(
                    "https://cdn.webshopapp.com/shops/186401/files/483432663/1652x2313x2/yonex-yonex-astrox-99-pro-badminton-racket-2025-gr.jpg",
                    "https://cdn.webshopapp.com/shops/186401/files/483432666/1652x2313x2/yonex-yonex-astrox-99-pro-badminton-racket-2025-gr.jpg",
                    "https://cdn.webshopapp.com/shops/186401/files/483432668/1652x2313x2/yonex-yonex-astrox-99-pro-badminton-racket-2025-gr.jpg"
            );
            case "Yonex AC354EX Badminton Net" -> List.of(
                    "https://imgs.search.brave.com/fN829AHhIMOgBLjFmWjG-EusnusqUjQ52gBpAemhT1Q/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/Y2x1YmplcnNleXN2/LmNvbS93cC1jb250/ZW50L3VwbG9hZHMv/MjAyNS85LzE3NTc0/NzY1ODYveW9uZXgt/YWMzMzQtcG9ydGFi/bGUtYmFkbWludG9u/LW5ldC0xNzU3NDc2/NTg5LndlYnA",
                    "https://imgs.search.brave.com/wID2SCWkMRH9xT2WBHfjyKRws4VNLZFfDJrJbLv22a0/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/dGVubmlzbnV0cy5j/b20vaW1hZ2VzL3By/b2R1Y3QvbWFpbi9B/QzMzNEVYLTAwN19B/X2xyLmpwZz85Ng"
            );
            case "Victor Professional Net" -> List.of(
                    "https://imgs.search.brave.com/nFv9LLUnLxoU20D3NOAJcxvxglUAZxbZWhfWVJpcUyY/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/c2FrdXJhc3BvcnQu/Y29tLzEyMS1sYXJn/ZV9kZWZhdWx0L25l/dC1pbnRlcm5hdGlv/bmFsLXRvdXJuYW1l/bnQtYmFkbWludG9u/LW5ldC12aWN0b3Iu/anBn",
                    "https://imgs.search.brave.com/cH8dTDJpG9juRfuFoGs-PsUr5t7VS6dJUYJzre2IYAs/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/c2FrdXJhc3BvcnQu/Y29tLzEyMS1tZWRp/dW1fZGVmYXVsdC9u/ZXQtaW50ZXJuYXRp/b25hbC10b3VybmFt/ZW50LWJhZG1pbnRv/bi1uZXQtdmljdG9y/LmpwZw"
            );
            case "Molten BG4500" -> List.of(
                    "https://imgs.search.brave.com/icSfTJdcIWhgNxHFQtWPPb-uixctkUdevIPYNDxrgd0/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9pNS53/YWxtYXJ0aW1hZ2Vz/LmNvbS9zZW8vTW9s/dGVuLUJHNDUwMC1D/b21wb3NpdGUtRklC/QS1CYXNrZXRiYWxs/LU9mZmljaWFsLVNp/emUtNy0yOS01X2Mx/YzU5OWQwLTRkMDIt/NDVhNS05NjdhLTJl/NmViYWNjMTE2ZC4x/OGM0ODViMjY4NjAw/YTNmNWYzYmUyZjcz/YTk1MmZhNy5qcGVn/P29kbkhlaWdodD01/NzMmb2RuV2lkdGg9/NTczJm9kbkJnPUZG/RkZGRg",
                    "https://imgs.search.brave.com/HQD1sXC9KTGXtUU0Z_wKX-SNSq3IG-G10AQf8gqbxZQ/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NTFHdW1XY1NoOUwu/anBn"
            );
            case "Spalding TF-1000" -> List.of(
                    "https://imgs.search.brave.com/sQDmluS48Ps2hkyOquDcya6kYYCXkHiVpvL_fAJsJSQ/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93b2x2/ZXJpbmVzcG9ydHMu/Y29tL2Nkbi9zaG9w/L3Byb2R1Y3RzL0JB/NjM4UF9fRlJPTlRT/SURFXzgwMHguanBn/P3Y9MTYyNTE1MjU0/Mw",
                    "https://imgs.search.brave.com/CYvBWSF7nhW6klX5yWXwgwLLx1-WJHis_Xnyc6RHjlc/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NzFEZnF4d3NxM1Mu/anBn"
            );
            case "Wilson Evolution" -> List.of(
                "https://imgs.search.brave.com/sgkSHKvP1gSvGGvyJiL4Im4mo9urAtGYwxLFzDlHPIU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9taWR3/YXlzcG9ydHMuY29t/L2Nkbi9zaG9wL2Zp/bGVzL1dpbHNvbkV2/b2x1dGlvbkdhbWVC/YXNrZXRiYWxsXzEu/cG5nP3Y9MTc2MjE5/ODgxNg",
                "https://imgs.search.brave.com/hU9qD2vruIFLvdu8tlRiGtnke7K9bLEPWvNeXiY-Xys/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9taWR3/YXlzcG9ydHMuY29t/L2Nkbi9zaG9wL2Zp/bGVzL1dpbHNvbkV2/b2x1dGlvbkdhbWVC/YXNrZXRiYWxsXzIu/cG5nP3Y9MTczNTA0/MTQwMw"
            );
            case "Spalding Standard Rim" -> List.of(
                    "https://imgs.search.brave.com/HyhITPkhGbhKx5CFc3w8kyaHT2KK7xEn3pfD-Z3wk28/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/ZHVuaGFtc3Nwb3J0/cy5jb20vbWVkaWEv/NjYvZTcvYjUvMTc0/NzEzNzk5OS8wMDk3/MDEzNDcwNjI0X2ts/MS5qcGc_dHM9MTc0/NzEzNzk5OQ",
                    "https://imgs.search.brave.com/0s2Q9vbXurqACMQElLupOi-zp2nfA-xZzoXeJPsF-vA/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/ZHVuaGFtc3Nwb3J0/cy5jb20vbWVkaWEv/MjkvY2MvMGMvMTc0/NzEzODAwMS8wMDk3/MDEzNDcwNjI0X2ts/My5qcGc_dHM9MTc0/NzEzODAwMQ"
            );
            case "Molten Basketball Rim" -> List.of(
                    "https://imgs.search.brave.com/_5MMwHbU-B34HuvJe3gaJymCHHa4oFGZjEw2Lpe8BiU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tZWRp/YS5nZXR0eWltYWdl/cy5jb20vaWQvNDgx/NjY5NTM3L3ZlY3Rv/ci9iYXNrZXRiYWxs/LWhvb3AuanBnP3M9/NjEyeDYxMiZ3PTAm/az0yMCZjPUJ1bjFs/TlVoLVpybmc2RWVr/N1lsLU8yZ3lKd3pa/WGNydXdLLWFMZ2RJ/QzQ9",
                    "https://imgs.search.brave.com/LAs5Q2W3iPw2YmfPtLJEbBuw314tt51xh_JQCip-4pU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tZWRp/YS5pc3RvY2twaG90/by5jb20vaWQvMTcx/MzA1OTczL3Bob3Rv/L2Jhc2tldGJhbGwt/aG9vcC5qcGc_cz02/MTJ4NjEyJnc9MCZr/PTIwJmM9X2x4cEtl/SldFZGlwcm95SFFS/NEJYOXJ4eWZ0amxN/RDdZUHFvZkRJb0Y1/TT0"
            );
            case "Spalding Acrylic Backboard" -> List.of(
                    "https://imgs.search.brave.com/o4WvLY0csuaaAJymFiMHDHv05tCRehIk8NCjsMi2yqE/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9pNS53/YWxtYXJ0aW1hZ2Vz/LmNvbS9zZW8vU3Bh/bGRpbmctNjAtaW5j/aC1BY3J5bGljLVNj/cmV3LUphY2stUG9y/dGFibGUtQmFza2V0/YmFsbC1Ib29wLVN5/c3RlbV82OGU4NDE1/MS1hYTc4LTRkYmQt/YjNiZi0yMTVjYjNl/Y2Q5YmMuMjVkNzhh/NGEwNzczMmQ4YjU0/YTA2YTU0YzViZTk5/NzQuanBlZz9vZG5I/ZWlnaHQ9NTc2Jm9k/bldpZHRoPTU3NiZv/ZG5CZz1GRkZGRkY",
                    "https://imgs.search.brave.com/GkXH1Yoou-p6GmVjHqjC3DG-_AaF1LXm3Ki0yM0aIRU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NjFvUkJjLXZWTEwu/anBn"
            );
            case "Wilson Tempered Glass Backboard" -> List.of(
                "https://imgs.search.brave.com/OOQfbz19oU3LW6fFkl2ANzzfcD2j_wHdG0kh24rZMYU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9wcm9z/cG9ydHNlcXVpcC5j/b20vY2RuL3Nob3Av/cHJvZHVjdHMvamF5/cHJvLXRpdGFuLXJl/Y3Rhbmd1bGFyLXJl/cGxhY2VtZW50LWJh/Y2tib2FyZC10ZW1w/ZXJlZC1nbGFzcy0y/OTg4OTg1MjgwMTEz/M181NDB4LnBuZz92/PTE3NDcxNTMwODE",
                "https://imgs.search.brave.com/3O0YG2jXMbBNNQvaaSnBl2NIrxpeziWh0wDHoeNGPc4/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/YW50aGVtLXNwb3J0/cy5jb20vbWVkaWEv/Y2F0YWxvZy9wcm9k/dWN0L2NhY2hlLzBl/ZTA1MGMzZmZjMzU1/NTcwOWI5YmI2MDYy/ZjRkN2U5L2EvNS9h/NTUtMzgxLW5ldy5q/cGc"
            );
            case "Wilson Blade 98" -> List.of(
                "https://imgs.search.brave.com/VMWnogVVFAh23Gd4aB1HZUpEK9cO57cNKpxtbd8AFh4/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NjFkUi1EQlBWRUwu/anBn",
                "https://imgs.search.brave.com/PL8dvxO7YlAQNY46kBC7PuPKOCm6Txx6ra2cTn30KZ0/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/c3BvcnRzYmFzZW1l/bnQuY29tL2Nkbi9z/aG9wL2ZpbGVzLzEw/MDI2OTYxNy5CbGFk/ZTk4LjIucG5nP2Ny/b3A9Y2VudGVyJmhl/aWdodD04MDAmdj0x/NzE2OTE3MDA1Jndp/ZHRoPTgwMA"
            );
            case "Babolat Pure Drive" -> List.of(
                    "https://imgs.search.brave.com/I_kTBWBxcGcxdxRrcabjAAv49WPnEYIaUSzIXcHmUw4/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly90ZW5u/aXNyYWNxdWV0cy5j/b20vY2RuL3Nob3Av/ZmlsZXMvMzAzNDZf/NTQweC5qcGc_dj0x/NzQ3MzUyMTU2",
                    "https://imgs.search.brave.com/0n3Lj4s1b2n-HKyC0V7ogVSfGYfQgpBkASOSpyUX0fk/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly93d3cu/cHJvcmFja2V0Lm5l/dC9jZG4vc2hvcC9m/aWxlcy8xMDE1NTRQ/VC1QRF9URUFNX0dF/TjExX1MtMTAwLTUt/QnVtcGVyLmpwZz92/PTE3MzcwODQ2NDQm/d2lkdGg9MjAwMA"
            );
            case "Head Speed MP" -> List.of(
                    "https://imgs.search.brave.com/tm5Act2ivGDN_EkPWsGSW5RZbvlrvzEQsHE4e5nm_Ms/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9zaG9w/LnNicGlja2xlYmFs/bHNob3AuY29tL2Nk/bi9zaG9wL2ZpbGVz/L3NwZWVkLW1wLTIw/MjQud2VicD92PTE3/NjcxMzIxMzgmd2lk/dGg9MjAwMA",
                    "https://imgs.search.brave.com/NOE1QkApzXQZsyWfWjMjLbCjWHDIcRcLivH7DC3ffEs/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9hbGx0/aGluZ3N0ZW5uaXMu/Y28udWsvY2RuL3No/b3AvZmlsZXMvSGVh/ZFNwZWVkTVBfMjAy/NF80LnBuZz92PTE3/ODEzNDU3Nzcmd2lk/dGg9MjA0OA"
            );
            case "Wilson US Open" -> List.of(
                "https://imgs.search.brave.com/x9aY2KKDaczObC_-VqlEa_eJdlBSPMxQUj8vNXzWDLU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NjEycU1kWWIzeEwu/anBn",
                "https://imgs.search.brave.com/D1PQNkvA8JJ16oa2ef3wGIpS1SVpFboPWv3DcxbbILU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9hbGx0/aGluZ3N0ZW5uaXMu/Y28udWsvY2RuL3No/b3AvZmlsZXMvV2ls/c29uVVNPcGVuQmFs/bHM0LnBuZz92PTE3/ODIyNDY0NTEmd2lk/dGg9MjA0OA"
            );
            case "Babolat Gold All Court" -> List.of(
                    "https://imgs.search.brave.com/LP3dH-LmE1S0hu1AZML81kwLxxLpMvRXbNEFkS_x4CU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9wcm9r/aWNrc3BvcnRzLmNv/bS9jZG4vc2hvcC9m/aWxlcy9nb2xkY291/cnQyXzM2MGU0MDVl/LTE2NTEtNDFmYy05/Y2U0LWU0ZmI3ODdj/M2I1MC5qcGc_dj0x/NzA5MTIxODg1Jndp/ZHRoPTE5NDY",
                    "https://imgs.search.brave.com/1cfezbFoeaesiX6-9zrwwp7uSDc5kZ170jhBqjJBXNE/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9jZG4u/c3RyaW5nZXJzd29y/bGQuY29tL3dwLWNv/bnRlbnQvdXBsb2Fk/cy8yMDI0LzEwL2Fz/emlwbnkzcHJtLmpw/Zw"
            );
            case "Wilson Super Tour Bag" -> List.of(
                    "https://imgs.search.brave.com/kgUMdDsxeglGzaRV-F_N-uZ7bo5kOLvVc6Z0nmoDo3c/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9pbWcu/dGVubmlzLXdhcmVo/b3VzZS5jb20vd2F0/ZXJtYXJrL3JzLnBo/cD9wYXRoPUJQU1Q5/LTEuanBnJm53PTQ1/NQ",
                    "https://imgs.search.brave.com/VrNMCgWu3qUGLr6Pwz-c_wwyhHgiQUpqLa8mWyWvqvw/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NjFzaWsyalNtVUwu/anBn"
            );
            case "Babolat Pure Aero Bag" -> List.of(
                    "https://imgs.search.brave.com/CqyKsWkUawTLeGFkD0UVJmy_EU-X06nchKWoA3tYPjQ/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9tLm1l/ZGlhLWFtYXpvbi5j/b20vaW1hZ2VzL0kv/NTE1Wll0Rm1FWEwu/anBn",
                    "https://imgs.search.brave.com/AqsA95v6B6yiAG3ACN_KWI725yPkPnBPVzGDaceKce8/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9vbGV0/ZW5uaXMuY29tL2Nk/bi9zaG9wL2ZpbGVz/L0I3NTEyMzgtMTAw/TVktMV8xXzVjMGEy/NjQwLTY0YjAtNDFl/Ni04NWQwLTAxNWJj/NWFjZjQzYi5qcGc_/dj0xNzcyOTE5ODk5/JndpZHRoPTEwMTA"
            );
            case "Tạ tay 5kg" -> List.of(
                    "https://imgs.search.brave.com/neVfDqmRr8faTn8Jbc4bjppdVvZ51W1RIsydmy562Hc/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9iaXp3/ZWIuZGt0Y2RuLm5l/dC8xMDAvNDE5Lzc5/MS9wcm9kdWN0cy90/YS10YXktbmh1YS01/a2ctMS5qcGc_dj0x/NjcwOTE1Njg2MTcw",
                    "https://imgs.search.brave.com/K_1SSwGcqggsEy6VIE1AFOCXKMZgUS46Nk9hCBF0Wlw/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly90aGll/dGJpdGhldGhhby52/bi93cC1jb250ZW50/L3VwbG9hZHMvMjAy/My8wNS90YS10YXkt/Ym9jLW5odWEtNWtn/LmpwZw"
            );
                case "Tạ tay 10kg" -> List.of(
                    "https://imgs.search.brave.com/y-MLNIkFUhM2HRhXsuCorzCRHCFzP3Dca7tol2VkpKw/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly90aGV0/aGFva2hvZS52bi93/cC1jb250ZW50L3Vw/bG9hZHMvMjAxOC8w/OC90YS10YXktbmh1/YS0xMGtnLmpwZw",
                    "https://imgs.search.brave.com/y0esJBz8TcLVB6CsUSNOcpF9VSuHtSFHYCXXttWJPsA/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9iaXp3/ZWIuZGt0Y2RuLm5l/dC8xMDAvMjMyLzc5/My9maWxlcy90YS10/YXktZ2lhLXJlLWxv/YWktMTBrZy5qcGc_/dj0xNjA2MjMwNTk2/MDQx"
                );
            case "Tạ tay 15kg" -> List.of(
                    "https://imgs.search.brave.com/4rJTrZbuMRS9WFsbZfj47UERZvq5ceiM7rQPA0F-BP4/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9ib2Zp/dC52bi93cC1jb250/ZW50L3VwbG9hZHMv/MjAyMC8wMy90YS1i/b2ZpdC0xNWtnLTEu/anBn",
                    "https://imgs.search.brave.com/wdzL0B4k0d7ips8_2AriE2PkADg8FeFtjfi0azd6T8M/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9zYW92/aWV0cGhhdC52bi93/cC1jb250ZW50L3Vw/bG9hZHMvMjAyMC8w/My90YS1ib2ZpdC0x/NWtnLmpwZw"
            );
            case "Tạ tay 20kg" -> List.of(
                    "https://imgs.search.brave.com/qDkkZwtBOL0d6Zv-8FJiFiYt2nyC1MQDDNo_Mtm_VHA/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9wcm9k/dWN0LmhzdGF0aWMu/bmV0LzIwMDAwMDA3/Njc5My9wcm9kdWN0/L2pvcmRhbl8yMGtn/X2FlZWU5MDNjNDkx/ZTQ3OGRhZmYxNmY1/ZjYxY2VhOTVhX2dy/YW5kZS5wbmc",
                    "https://imgs.search.brave.com/18Ed0UTRXktNUuL6EV-cPMhBSc70PLuj0v_a1vW_DaU/rs:fit:860:0:0:0/g:ce/aHR0cHM6Ly9jZi5z/aG9wZWUudm4vZmls/ZS92bi0xMTEzNDIw/Ny03cjk4by1sc3M2/NDI1ZmswNWczNA"
            );

            default -> List.of();
        };
    }

    // =========================================================
    // Tên sản phẩm
    // =========================================================

    private List<String> getProductNames(String subCategoryName) {

        return switch (subCategoryName) {

            case "Quả bóng" -> List.of(
                    "Nike Flight",
                    "Adidas UCL League",
                    "Puma Orbita",
                    "Molten F5G",
                    "Select Numero 10"
            );

            case "Găng tay thủ môn" -> List.of(
                    "Adidas Predator Pro",
                    "Nike Phantom Goalkeeper",
                    "Puma Future Ultimate",
                    "Uhlsport Absolutgrip",
                    "Reusch Attrakt Gold"
            );

            case "Áo bóng đá" -> List.of(
                    "Nike Dri-FIT Football Jersey",
                    "Adidas Tiro 24 Jersey",
                    "Puma TeamCUP Jersey"
            );


            case "Quả cầu lông" -> List.of(
                    "Yonex Aerosensa 30",
                    "Yonex Aerosensa 50"
            );

            case "Vợt cầu lông" -> List.of(
                    "Yonex Astrox 99",
                    "Yonex Nanoflare 800"
            );

            case "Lưới cầu lông" -> List.of(
                    "Yonex AC354EX Badminton Net",
                    "Victor Professional Net"
            );

            case "Bóng rổ" -> List.of(
                    "Molten BG4500",
                    "Spalding TF-1000",
                    "Wilson Evolution"
            );

            case "Vòng rổ" -> List.of(
                    "Spalding Standard Rim",
                    "Molten Basketball Rim"
            );

            case "Bảng rổ" -> List.of(
                    "Spalding Acrylic Backboard",
                    "Wilson Tempered Glass Backboard"
            );


            case "Vợt tennis" -> List.of(
                    "Wilson Blade 98",
                    "Babolat Pure Drive",
                    "Head Speed MP"
            );

            case "Bóng tennis" -> List.of(
                    "Wilson US Open",
                    "Babolat Gold All Court"
            );

            case "Túi tennis" -> List.of(
                    "Wilson Super Tour Bag",
                    "Babolat Pure Aero Bag"
            );

            case "Tạ tay" -> List.of(
                    "Tạ tay 5kg",
                    "Tạ tay 10kg",
                    "Tạ tay 15kg",
                    "Tạ tay 20kg"
            );

            case "Tạ đòn" -> List.of(
                    "Thanh tạ Olympic 1.8m",
                    "Thanh tạ Olympic 2.2m",
                    "Thanh tạ EZ Curl",
                    "Thanh tạ Straight Bar",
                    "Thanh tạ Powerlifting"
            );

            case "Dây kháng lực" -> List.of(
                    "Dây kháng lực Light",
                    "Dây kháng lực Medium",
                    "Dây kháng lực Heavy"
            );


            default -> List.of(
                    subCategoryName + " Premium",
                    subCategoryName + " Standard",
                    subCategoryName + " Pro",
                    subCategoryName + " Sport",
                    subCategoryName + " Training"
            );
        };
    }

    // =========================================================
    // Brand
    // =========================================================

    private String getBrand(String productName) {

        return switch (productName) {

            // =========================
            // Bóng đá
            // =========================
            case "Nike Flight",
                 "Nike Phantom Goalkeeper",
                 "Nike Football Shin Guards" -> "Nike";

            case "Adidas UCL League",
                 "Adidas Predator Pro",
                 "Adidas Training Cones",
                 "Adidas Tiro 24 Jersey" -> "Adidas";

            case "Puma Orbita",
                 "Puma Future Ultimate",
                 "Puma TeamCUP Jersey",
                 "Puma Football Socks" -> "Puma";

            case "Molten F5G" -> "Molten";

            case "Select Numero 10" -> "Select";

            case "Uhlsport Absolutgrip" -> "Uhlsport";

            case "Reusch Attrakt Gold" -> "Reusch";


            // =========================
            // Cầu lông
            // =========================
            case "Yonex Aerosensa 30",
                 "Yonex Aerosensa 50",
                 "Yonex Astrox 99",
                 "Yonex Nanoflare 800",
                 "Yonex AC354EX Badminton Net" -> "Yonex";

            case "Victor Champion No.1",
                 "Victor Thruster K",
                 "Victor Professional Net" -> "Victor";

            case "Li-Ning Tournament Net" -> "Li-Ning";


            // =========================
            // Bóng rổ
            // =========================
            case "Molten BG4500",
                 "Molten Basketball Rim",
                 "Molten Training Backboard" -> "Molten";

            case "Spalding TF-1000",
                 "Spalding Standard Rim",
                 "Spalding Acrylic Backboard" -> "Spalding";

            case "Wilson Evolution" -> "Wilson";

            case "Nike Basketball Sleeve" -> "Nike";

            case "Adidas Basketball Socks" -> "Adidas";


            // =========================
            // Tennis
            // =========================
            case "Wilson Blade 98",
                 "Wilson US Open",
                 "Wilson Super Tour Bag",
                 "Wilson Tennis Overgrip" -> "Wilson";

            case "Babolat Pure Drive",
                 "Babolat Gold All Court",
                 "Babolat Pure Aero Bag",
                 "Babolat Pro Tour Grip" -> "Babolat";

            case "Head Speed MP" -> "Head";

            default -> "ThangSport";
        };
    }

    private BigDecimal getPrice(int index) {

        return switch (index) {

            case 0 -> BigDecimal.valueOf(250000);

            case 1 -> BigDecimal.valueOf(400000);

            case 2 -> BigDecimal.valueOf(600000);

            case 3 -> BigDecimal.valueOf(850000);

            case 4 -> BigDecimal.valueOf(1200000);

            default -> BigDecimal.valueOf(300000);
        };
    }
}
