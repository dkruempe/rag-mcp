package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.dkruempe.kb.web.pdf.PdfPageService;
import io.github.dkruempe.kb.web.pdf.PdfPageService.PageImage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The PNG endpoint is the default viewer's page source. It must stay an
 * anonymous, cacheable image response and reject anything it cannot serve.
 */
class DocumentPdfPageImageControllerTest {

    private static final String ETAG = "\"abc123-p2-w1600\"";
    private static final byte[] PNG = {
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x01
    };

    private PdfPageService pages;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        pages = mock(PdfPageService.class);
        mvc = MockMvcBuilders
                .standaloneSetup(new DocumentPdfPageImageController(pages))
                .build();
    }

    @Test
    void servesTheRenderedPageAsPngWithSecurityHeaders() throws Exception {
        when(pages.image(1L, 2, 1600)).thenReturn(new PageImage(PNG, 2, 3, 1600, ETAG));

        MvcResult result = mvc.perform(get("/document/1/pdf/page/2/image"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string(HttpHeaders.ETAG, ETAG))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        "private, max-age=3600, must-revalidate"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"))
                .andReturn();

        byte[] body = result.getResponse().getContentAsByteArray();
        assertThat(result.getResponse().getContentLength()).isEqualTo(body.length);
        assertThat(body).isEqualTo(PNG);
    }

    @Test
    void explicitWidthIsForwardedToTheService() throws Exception {
        when(pages.image(1L, 2, 800)).thenReturn(new PageImage(PNG, 2, 3, 800, null));

        mvc.perform(get("/document/1/pdf/page/2/image").param("width", "800"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));

        verify(pages).image(1L, 2, 800);
    }

    @Test
    void matchingEtagReturnsNotModified() throws Exception {
        when(pages.image(1L, 2, 1600)).thenReturn(new PageImage(PNG, 2, 3, 1600, ETAG));

        mvc.perform(get("/document/1/pdf/page/2/image")
                        .header(HttpHeaders.IF_NONE_MATCH, ETAG))
                .andExpect(status().isNotModified())
                .andExpect(content().bytes(new byte[0]))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        "private, max-age=3600, must-revalidate"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void nonMatchingEtagReturnsTheImage() throws Exception {
        when(pages.image(1L, 2, 1600)).thenReturn(new PageImage(PNG, 2, 3, 1600, ETAG));

        mvc.perform(get("/document/1/pdf/page/2/image")
                        .header(HttpHeaders.IF_NONE_MATCH, "\"abc123-p1-w1600\""))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string(HttpHeaders.ETAG, ETAG));
    }

    @Test
    void headReturnsMetadataWithoutABody() throws Exception {
        when(pages.image(1L, 1, 1600)).thenReturn(new PageImage(PNG, 1, 3, 1600, ETAG));

        // Standalone MockMvc does not suppress the body for HEAD the way a
        // servlet container does, so only the metadata contract is asserted.
        mvc.perform(head("/document/1/pdf/page/1/image"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, ETAG))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"));
    }

    @Test
    void unknownDocumentIsNotFound() throws Exception {
        when(pages.image(999L, 1, 1600))
                .thenThrow(new PdfPageService.PdfPageNotFoundException());

        mvc.perform(get("/document/999/pdf/page/1/image"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void invalidDocumentIdIsNotFoundWithoutServiceAccess() throws Exception {
        mvc.perform(get("/document/not-a-number/pdf/page/1/image"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/document/0/pdf/page/1/image"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(pages);
    }

    @Test
    void invalidPageIsNotFoundWithoutServiceAccess() throws Exception {
        mvc.perform(get("/document/1/pdf/page/not-a-number/image"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/document/1/pdf/page/0/image"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(pages);
    }

    @Test
    void invalidWidthIsNotFoundWithoutServiceAccess() throws Exception {
        for (String width : new String[] {"0", "479", "2401", "99999", "-1", "wide", "1600px"}) {
            mvc.perform(get("/document/1/pdf/page/1/image").param("width", width))
                    .andExpect(status().isNotFound());
        }

        verifyNoInteractions(pages);
    }

    @Test
    void missingWidthUsesTheDefault() throws Exception {
        when(pages.image(anyLong(), anyInt(), anyInt()))
                .thenReturn(new PageImage(PNG, 1, 1, 1600, null));

        mvc.perform(get("/document/1/pdf/page/1/image").param("width", " "))
                .andExpect(status().isOk());

        verify(pages).image(1L, 1, PdfPageService.DEFAULT_IMAGE_WIDTH);
    }
}
