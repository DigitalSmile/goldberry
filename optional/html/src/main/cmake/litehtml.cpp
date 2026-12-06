#include <litehtml.h>
#include <litehtml/el_image.h>
#include <litehtml/el_space.h>
#include <litehtml/el_text.h>
#include <litehtml/html_tag.h>
#include <litehtml/render_item.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <iomanip>
#include <limits>
#include <locale>
#include <map>
#include <set>
#include <sstream>
#include <stdexcept>
#include <string>
#include <string_view>
#include <vector>

#if defined(_WIN32)
#define PROBE_EXPORT __declspec(dllexport)
#else
#define PROBE_EXPORT __attribute__((visibility("default")))
#endif

namespace {

using namespace litehtml;
using Exchange = double (*)(const char*, std::size_t);

std::uint32_t argb(web_color color) {
    return (std::uint32_t{color.alpha} << 24) | (std::uint32_t{color.red} << 16)
        | (std::uint32_t{color.green} << 8) | color.blue;
}

bool rounded(const border_radiuses& radius) {
    return radius.top_left_x || radius.top_left_y || radius.top_right_x || radius.top_right_y
        || radius.bottom_right_x || radius.bottom_right_y || radius.bottom_left_x || radius.bottom_left_y;
}

template <typename Callback>
auto clip_geometry(const position& box, const border_radiuses& r, Callback receive) {
    return receive(box.x, box.y, box.width, box.height, r.top_left_x, r.top_left_y,
        r.top_right_x, r.top_right_y, r.bottom_right_x, r.bottom_right_y, r.bottom_left_x, r.bottom_left_y);
}

class ClippedHit {
public:
    ~ClippedHit() {
        for (auto item : hidden_) {
            item->skip(false);
        }
    }

    void exclude_clipped(render_item& item, bool inside_border, bool inside_content) {
        if (!inside_content) {
            if (!inside_border) {
                hide(item);
            } else {
                for (auto& child : item.children()) {
                    hide(*child);
                }
            }
        } else if (!inside_border) {
            // Fitting the two outlines separately can leave content outside the border curve.
            excluded_boxes_.push_back(&item);
        }
    }

    element::ptr at(render_item& root, pixel_t x, pixel_t y) {
        const auto accepts_box = [&](const std::shared_ptr<render_item>& item) {
            return item->is_visible() && std::find(excluded_boxes_.begin(), excluded_boxes_.end(), item.get())
                == excluded_boxes_.end();
        };
        while (!excluded_boxes_.empty()) {
            auto node = root.get_element_by_point(x, y, x, y, accepts_box);
            const auto bypassed = std::find_if(excluded_boxes_.begin(), excluded_boxes_.end(),
                [&](const auto item) { return item->src_el() == node; });
            if (bypassed == excluded_boxes_.end()) {
                return node;
            }
            // v0.10 can return a floated box after its stacking context rejected it.
            hide(**bypassed);
            excluded_boxes_.erase(bypassed);
        }
        return root.get_element_by_point(x, y, x, y, nullptr);
    }

private:
    void hide(render_item& item) {
        if (!item.skip()) {
            hidden_.push_back(&item);
            item.skip(true);
        }
    }

    std::vector<render_item*> hidden_;
    std::vector<render_item*> excluded_boxes_;
};

std::string compact_name(std::string_view text) {
    std::string result;
    bool separator = false;
    for (char c : text) {
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\f') {
            separator = !result.empty();
        } else {
            if (separator) {
                result.push_back(' ');
                separator = false;
            }
            result.push_back(c);
        }
    }
    return result;
}

struct WidthKeyOrder {
    using is_transparent = void;

    bool operator()(std::string_view left, std::string_view right) const {
        return left < right;
    }
};

class PreparedImage final : public el_image {
public:
    using el_image::el_image;

    void get_text(string& text) const override {
        text += get_attr("alt", "");
    }
};

class Probe final : public document_container {
public:
    Probe(const char* css, Exchange exchange, bool batched = false, bool memoize_widths = false,
          bool interactions = false)
        : css_(css), exchange_(exchange), batched_(batched), memoize_widths_(memoize_widths),
          interactions_(interactions) {}

    void render(const char* html, int width, int height) {
        viewport(width, height);
        auto document = load(html);
        document->render(viewport_.width);
        draw(*document);
    }

    void render_frames(const char* html, int width, int height, int resized_width, int resized_height) {
        document::ptr document;
        render_retained(document, html, width, height);
        render_retained(document, html, resized_width, resized_height);
    }

    void render_retained(document::ptr& document, const char* html, int width, int height) {
        begin_frame(width, height);
        if (document) {
            document->media_changed();
        } else {
            document = load(html);
            if (interactions_) {
                std::set<std::string_view> authored_ids;
                index_semantics(document->root(), authored_ids);
            }
        }
        frame(*document);
    }

    int hit(document& document, pixel_t x, pixel_t y, char* reply, int capacity) const {
        const auto root = document.root_render();
        if (!root || !viewport_.is_point_inside(x, y)) {
            return 0;
        }
        ClippedHit candidates;
        for (const auto& clip : rounded_overflow_) {
            if (clip.item->is_visible()) {
                const bool inside_border = contains(clip.border, clip.border_radius, x, y);
                const bool inside_content = contains(clip.content, clip.content_radius, x, y);
                candidates.exclude_clipped(*clip.item, inside_border, inside_content);
            }
        }
        for (auto node = candidates.at(*root, x, y); node; node = node->parent()) {
            const auto href = std::string_view(node->get_tagName()) == "a" ? node->get_attr("href") : nullptr;
            if (href) {
                const auto& id = semantic_ids_.at(node.get());
                const std::string_view destination = href;
                const auto length = id.size() + 1 + destination.size();
                if (length > static_cast<std::size_t>(capacity)) {
                    return -1;
                }
                id.copy(reply, id.size());
                reply[id.size()] = '\t';
                destination.copy(reply + id.size() + 1, destination.size());
                return static_cast<int>(length);
            }
        }
        return 0;
    }

    uint_ptr create_font(const font_description& description, const document*, font_metrics* metrics) override {
        const auto size = description.size;
        metrics->font_size = size;
        metrics->ascent = pixel("FONT", size, "ascent");
        metrics->descent = pixel("FONT", size, "descent");
        metrics->height = pixel("FONT", size, "height");
        metrics->x_height = pixel("FONT", size, "x_height");
        metrics->ch_width = measure_width(size, "0");
        metrics->draw_spaces = false;
        sizes_.push_back(size);
        return sizes_.size();
    }

    void delete_font(uint_ptr) override {}

    pixel_t text_width(const char* text, uint_ptr font) override {
        return measure_width(sizes_.at(font - 1), text);
    }

    void draw_text(uint_ptr, const char* text, uint_ptr font, web_color color, const position& pos) override {
        paint("TEXT", pos.x, pos.y, sizes_.at(font - 1), argb(color), text);
    }

    pixel_t pt_to_px(float points) const override { return points * (96.0f / 72.0f); }
    pixel_t get_default_font_size() const override { return 16; }
    const char* get_default_font_name() const override { return "Goldberry Probe"; }

    void load_image(const char* source, const char*, bool) override {
        image_available(source);
    }

    void get_image_size(const char* source, const char*, size& result) override {
        result.width = pixel("IMAGE_WIDTH", source);
        result.height = pixel("IMAGE_HEIGHT", source);
    }

    void draw_image(uint_ptr, const background_layer& layer, const std::string& url, const std::string&) override {
        if (!image_available(url)) {
            return;
        }
        if (layer.repeat != background_repeat_no_repeat) {
            throw std::runtime_error("repeating backgrounds are outside the probe");
        }
        const auto& box = layer.origin_box;
        auto visible = box.intersect(layer.clip_box);
        if (visible.empty()) {
            return;
        }
        in_layer(layer, [&] {
            const auto needs_clip = !(visible == box);
            if (needs_clip) {
                set_clip(layer.clip_box, {});
            }
            paint("IMAGE", box.x, box.y, box.width, box.height, url);
            if (needs_clip) {
                del_clip();
            }
        });
    }

    void draw_solid_fill(uint_ptr, const background_layer& layer, const web_color& color) override {
        const auto& box = layer.clip_box;
        if (box.width > 0 && box.height > 0) {
            in_layer(layer, [&] { paint("RECT", box.x, box.y, box.width, box.height, argb(color)); });
        }
    }

    void draw_linear_gradient(uint_ptr, const background_layer& layer,
            const background_layer::linear_gradient& gradient) override {
        in_layer(layer, [&] {
            const auto& box = layer.clip_box;
            auto wire = message("LINEAR", box.x, box.y, box.width, box.height,
                gradient.start.x, gradient.start.y, gradient.end.x, gradient.end.y);
            for (const auto& stop : gradient.color_points) {
                wire << '\t' << stop.offset << '\t' << argb(stop.color);
            }
            paint_record(wire.str());
        });
    }

    void draw_radial_gradient(uint_ptr, const background_layer&, const background_layer::radial_gradient&) override {
        throw std::runtime_error("radial gradients are outside the probe");
    }

    void draw_conic_gradient(uint_ptr, const background_layer&, const background_layer::conic_gradient&) override {
        throw std::runtime_error("conic gradients are outside the probe");
    }

    void draw_borders(uint_ptr, const borders& border, const position& box, bool) override {
        if (!border.is_visible()) {
            return;
        }
        const auto& first = border.top;
        const auto same = [&](const auto& edge) {
            return edge.width == first.width && edge.style == border_style_solid && edge.color == first.color;
        };
        const auto& r = border.radius;
        if (!same(first) || !same(border.right) || !same(border.bottom) || !same(border.left)
            || r.top_left_x != r.top_left_y || r.top_left_x != r.top_right_x || r.top_left_x != r.top_right_y
            || r.top_left_x != r.bottom_right_x || r.top_left_x != r.bottom_right_y
            || r.top_left_x != r.bottom_left_x || r.top_left_x != r.bottom_left_y) {
            throw std::runtime_error("only uniform solid borders are in the probe");
        }
        paint("BORDER", box.x, box.y, box.width, box.height, first.width, r.top_left_x, argb(first.color));
    }

    void draw_list_marker(uint_ptr, const list_marker&) override {
        throw std::runtime_error("list markers are outside the probe");
    }

    void set_caption(const char*) override {}
    void set_base_url(const char*) override {}
    void link(const document::ptr&, const element::ptr&) override {}
    void on_anchor_click(const char* href, const element::ptr& link) override {
        const auto id = semantic_ids_.find(link.get());
        activated_id_ = id == semantic_ids_.end() ? "" : id->second;
        activated_href_ = href;
    }
    void on_mouse_event(const element::ptr&, mouse_event) override {}
    void set_cursor(const char*) override {}

    void transform_text(string&, text_transform transform) override {
        if (transform != text_transform_none) {
            throw std::runtime_error("text transforms are outside the probe");
        }
    }

    void import_css(string& text, const string& url, string&) override {
        if (url == "fixture.css" && send("CSS", url) == 1) {
            text = css_;
        }
    }

    void set_clip(const position& box, const border_radiuses& r) override {
        clip_geometry(box, r, [&](const auto... geometry) { paint("PUSH_CLIP", geometry...); });
        ++clip_depth_;
    }

    void del_clip() override {
        if (clip_depth_ == 0) {
            throw std::runtime_error("empty clip stack");
        }
        paint("POP_CLIP");
        --clip_depth_;
    }

    void get_viewport(position& result) const override { result = viewport_; }

    element::ptr create_element(const char* tag, const string_map& attributes, const document::ptr& document) override {
        if (std::string_view(tag) != "img") {
            return {};
        }
        if (auto source = attributes.find("src"); source != attributes.end() && image_available(source->second)) {
            return std::make_shared<PreparedImage>(document);
        }
        // The parser still applies the original tag and attributes to this element.
        auto fallback = std::make_shared<html_tag>(document);
        if (auto alt = attributes.find("alt"); alt != attributes.end()) {
            auto text = compact_name(alt->second);
            split_text(text.c_str(),
                [&](const char* word) { fallback->appendChild(std::make_shared<el_text>(word, document)); },
                [&](const char* space) { fallback->appendChild(std::make_shared<el_space>(space, document)); });
        }
        return fallback;
    }

    void get_media_features(media_features& media) const override {
        media.type = media_type_screen;
        media.width = media.device_width = viewport_.width;
        media.height = media.device_height = viewport_.height;
        media.color = 8;
        media.resolution = 96;
    }

    void get_language(string& language, string& culture) const override {
        language = "en";
        culture = "";
    }

private:
    using Layout = std::map<const element*, std::vector<const render_item*>>;

    struct RoundedOverflow {
        render_item* item;
        position border;
        border_radiuses border_radius;
        position content;
        border_radiuses content_radius;
    };

    static constexpr std::size_t maximum_batch_bytes = 8 * 1024 * 1024;
    static constexpr std::size_t maximum_width_entries = 4'096;
    static constexpr std::size_t maximum_width_key_bytes = 512 * 1024;
    static constexpr std::string_view generated_id_prefix = "litehtml-node-";

    const char* css_;
    position viewport_;
    Exchange exchange_;
    bool batched_;
    bool memoize_widths_;
    bool interactions_;
    std::map<const element*, std::string> semantic_ids_;
    std::vector<RoundedOverflow> rounded_overflow_;
    std::string activated_id_;
    std::string activated_href_;
    std::string batch_;
    std::vector<pixel_t> sizes_;
    std::size_t clip_depth_ = 0;
    std::map<pixel_t, std::map<std::string, pixel_t, WidthKeyOrder>> widths_;
    std::size_t width_attempts_ = 0;
    std::size_t width_hits_ = 0;
    std::size_t width_entries_ = 0;
    std::size_t width_key_bytes_ = 0;

    pixel_t measure_width(pixel_t size, std::string_view text) {
        ++width_attempts_;
        if (!memoize_widths_ || !std::isfinite(size)) {
            return pixel("WIDTH", size, text);
        }

        // The probe measures one fixed toolkit face, so only size and text vary.
        if (const auto font = widths_.find(size); font != widths_.end()) {
            if (const auto width = font->second.find(text); width != font->second.end()) {
                ++width_hits_;
                return width->second;
            }
        }

        const auto width = pixel("WIDTH", size, text);
        // shortcut: the per-document memo stops admitting keys when full; measure longer documents before adding eviction.
        if (width_entries_ < maximum_width_entries && text.size() <= maximum_width_key_bytes - width_key_bytes_) {
            widths_[size].emplace(std::string(text), width);
            ++width_entries_;
            width_key_bytes_ += text.size();
        }
        return width;
    }

    void begin_frame(int width, int height) {
        rounded_overflow_.clear();
        send("BEGIN", width, height);
        width_attempts_ = 0;
        width_hits_ = 0;
        viewport(width, height);
    }

    void viewport(int width, int height) {
        viewport_ = position(0, 0, static_cast<pixel_t>(width), static_cast<pixel_t>(height));
    }

    document::ptr load(const char* html) {
        auto loaded = document::createFromString(html, this);
        if (!loaded) {
            throw std::runtime_error("litehtml did not create a document");
        }
        return loaded;
    }

    void frame(document& document) {
        document.render(viewport_.width);
        send("READY");
        draw(document);
        send("WIDTH_STATS", width_attempts_, width_hits_, width_entries_, width_key_bytes_);
        if (interactions_) {
            // Media changes can leave old weak render references on DOM elements.
            Layout layout;
            collect_visible_items(document.root_render(), layout);
            snapshot(document.root(), layout, "");
            hit_checks(document);
        }
        send("END");
    }

    void collect_visible_items(const std::shared_ptr<render_item>& item, Layout& layout) {
        if (!item || !item->is_visible()) {
            return;
        }
        layout[item->src_el().get()].push_back(item.get());
        if (clips_children(*item)) {
            const auto content = item->get_placement();
            auto border = content;
            border += item->get_paddings();
            border += item->get_borders();
            const auto border_radius = item->css().get_borders().radius.calc_percents(border.width, border.height);
            if (rounded(border_radius)) {
                // Match draw_children: the clip starts at the content edge.
                auto content_radius = border_radius;
                content_radius -= item->get_borders();
                content_radius -= item->get_paddings();
                rounded_overflow_.push_back({item.get(), border, border_radius, content, content_radius});
            }
        }
        for (const auto& child : item->children()) {
            collect_visible_items(child, layout);
        }
    }

    static bool clips_children(const render_item& item) {
        return item.css().get_overflow() > overflow_visible && item.css().get_display() != display_inline;
    }

    bool contains(const position& box, const border_radiuses& radii, pixel_t x, pixel_t y) const {
        return box.is_point_inside(x, y) && (!rounded(radii) || clip_geometry(box, radii, [&](const auto... geometry) {
            return send("CLIP_HIT", geometry..., x, y) == 1;
        }));
    }

    static std::string_view semantic_role(const element& node) {
        const std::string_view tag = node.get_tagName();
        if (tag == "a" && node.get_attr("href")) {
            return "link";
        }
        if (tag.size() == 2 && tag.front() == 'h' && tag.back() >= '1' && tag.back() <= '6') {
            return "heading";
        }
        if (tag == "main") {
            return "main";
        }
        if (tag == "nav" || (tag == "section" && !compact_name(node.get_attr("aria-label", "")).empty())) {
            return "group";
        }
        return {};
    }

    void index_semantics(const element::ptr& node, std::set<std::string_view>& authored_ids) {
        if (!semantic_role(*node).empty()) {
            const std::string_view id = node->get_attr("id", "");
            constexpr std::string_view id_characters =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.:";
            const auto usable = !id.empty() && id.size() <= 128
                && id.substr(0, generated_id_prefix.size()) != generated_id_prefix
                && id.find_first_not_of(id_characters) == std::string_view::npos
                && authored_ids.insert(id).second;
            semantic_ids_.emplace(node.get(), usable ? std::string(id)
                : std::string(generated_id_prefix) + std::to_string(semantic_ids_.size() + 1));
        }
        for (const auto& child : node->children()) {
            index_semantics(child, authored_ids);
        }
    }

    void snapshot(const element::ptr& node, const Layout& layout, std::string_view parent) {
        if (node->css().get_display() == display_none
                || std::string_view(node->get_attr("aria-hidden", "")) == "true") {
            return;
        }

        const auto identity = semantic_ids_.find(node.get());
        if (auto items = layout.find(node.get()); items != layout.end() && identity != semantic_ids_.end()) {
            const auto& id = identity->second;
            const auto role = semantic_role(*node);
            const auto heading_level = role == "heading" ? std::string_view(node->get_tagName()).back() - '0' : 0;
            auto name = compact_name(node->get_attr("aria-label", ""));
            if (name.empty() && (role == "heading" || role == "link")) {
                std::string text;
                node->get_text(text);
                name = compact_name(text);
            }
            send("SEMANTIC", id, parent, role, heading_level, name);
            parent = id;

            if (role == "link") {
                send("LINK", id, node->get_attr("href"));
                position::vector boxes;
                for (const auto* item : items->second) {
                    boxes.clear();
                    item->get_rendering_boxes(boxes);
                    auto clip = viewport_;
                    for (auto ancestor = item->parent(); ancestor && !clip.empty(); ancestor = ancestor->parent()) {
                        if (clips_children(*ancestor)) {
                            clip = clip.intersect(ancestor->get_placement());
                        }
                    }
                    for (const auto& box : boxes) {
                        const auto region = box.intersect(clip);
                        if (!region.empty()) {
                            send("REGION", id, region.x, region.y, region.width, region.height);
                        }
                    }
                }
            }
        }

        for (const auto& child : node->children()) {
            snapshot(child, layout, parent);
        }
    }

    void hit_checks(document& document) {
        const auto count = send("POINT_COUNT");
        if (count > 32 || count != std::floor(count)) {
            throw std::runtime_error("invalid probe hit count");
        }
        for (auto index = 0; index < static_cast<int>(count); ++index) {
            const auto x = pixel("POINT_X", index);
            const auto y = pixel("POINT_Y", index);
            if (!viewport_.is_point_inside(x, y)) {
                throw std::runtime_error("probe hit lies outside the viewport");
            }
            activated_id_.clear();
            activated_href_.clear();
            position::vector redraw;
            document.on_lbutton_down(x, y, x, y, redraw);
            document.on_lbutton_up(x, y, x, y, redraw);
            document.on_button_cancel(redraw);
            send("HIT", index, activated_id_, activated_href_);
        }
    }

    void draw(document& document) {
        if (batched_) {
            batch_.assign("BATCH\t");
        }
        document.draw(0, 0, 0, &viewport_);
        if (clip_depth_ != 0) {
            throw std::runtime_error("unbalanced clips");
        }
        if (batched_) {
            exchange(batch_);
        }
    }

    void paint_record(const std::string& wire) {
        if (!batched_) {
            exchange(wire);
            return;
        }
        if (wire.size() > maximum_batch_bytes || batch_.size() + sizeof(std::uint32_t) + wire.size() > maximum_batch_bytes) {
            throw std::runtime_error("paint batch exceeds 8 MiB");
        }
        // Length framing leaves tabs and newlines in text runs untouched.
        const auto length = static_cast<std::uint32_t>(wire.size());
        for (auto shift = 0; shift < 32; shift += 8) {
            batch_.push_back(static_cast<char>((length >> shift) & 0xffu));
        }
        batch_.append(wire);
    }

    template <typename... Fields>
    void paint(std::string_view command, const Fields&... fields) {
        paint_record(message(command, fields...).str());
    }

    template <typename Paint>
    void in_layer(const background_layer& layer, Paint paint) {
        const auto needs_clip = rounded(layer.border_radius);
        if (needs_clip) {
            set_clip(layer.border_box, layer.border_radius);
        }
        paint();
        if (needs_clip) {
            del_clip();
        }
    }

    template <typename... Fields>
    static std::ostringstream message(std::string_view command, const Fields&... fields) {
        std::ostringstream result;
        result.imbue(std::locale::classic());
        result << std::setprecision(std::numeric_limits<pixel_t>::max_digits10) << command;
        ((result << '\t' << fields), ...);
        return result;
    }

    double exchange(const std::string& wire) const {
        const auto result = exchange_(wire.data(), wire.size());
        if (!std::isfinite(result) || result < 0 || result > std::numeric_limits<pixel_t>::max()) {
            throw std::runtime_error("callback rejected a probe operation");
        }
        return result;
    }

    template <typename... Fields>
    double send(std::string_view command, const Fields&... fields) const {
        return exchange(message(command, fields...).str());
    }

    template <typename... Fields>
    pixel_t pixel(std::string_view command, const Fields&... fields) const {
        return static_cast<pixel_t>(send(command, fields...));
    }

    bool image_available(std::string_view source) const {
        return !source.empty() && send("LOAD_IMAGE", source) == 1;
    }
};

class RetainedView {
public:
    RetainedView(const char* html, const char* css, Exchange exchange)
        : html_(html), css_(css), probe_(css_.c_str(), exchange, true, true, true) {}

    void layout(int width, int height) {
        probe_.render_retained(document_, html_.c_str(), width, height);
    }

    int hit(pixel_t x, pixel_t y, char* reply, int capacity) const {
        return document_ ? probe_.hit(*document_, x, y, reply, capacity) : 0;
    }

private:
    const std::string html_;
    const std::string css_;
    Probe probe_;
    document::ptr document_;
};

} // namespace

extern "C" PROBE_EXPORT int goldberry_litehtml_abi() noexcept {
    return 1;
}

#ifdef GOLDBERRY_LITEHTML_PROBE
extern "C" PROBE_EXPORT int goldberry_litehtml_probe(
        const char* html, const char* css, int width, int height, Exchange exchange) noexcept {
    if (!html || !css || width <= 0 || height <= 0 || !exchange) {
        return 1;
    }
    try {
        Probe(css, exchange).render(html, width, height);
        return 0;
    } catch (...) {
        return 2;
    }
}

extern "C" PROBE_EXPORT int goldberry_litehtml_probe_frames(const char* html, const char* css,
        int width, int height, int resized_width, int resized_height, int mode, Exchange exchange) noexcept {
    if (!html || !css || width <= 0 || height <= 0 || resized_width <= 0 || resized_height <= 0
            || mode < 0 || mode > 7 || !exchange) {
        return 1;
    }
    try {
        Probe(css, exchange, (mode & 1) != 0, (mode & 2) != 0, (mode & 4) != 0)
            .render_frames(html, width, height, resized_width, resized_height);
        return 0;
    } catch (...) {
        return 2;
    }
}

#endif

extern "C" PROBE_EXPORT void* goldberry_litehtml_view_open(const char* html, const char* css, Exchange exchange) noexcept {
    if (!html || !css || !exchange) {
        return nullptr;
    }
    try {
        return new RetainedView(html, css, exchange);
    } catch (...) {
        return nullptr;
    }
}

extern "C" PROBE_EXPORT int goldberry_litehtml_view_layout(void* view, int width, int height) noexcept {
    if (!view || width <= 0 || height <= 0) {
        return 1;
    }
    try {
        static_cast<RetainedView*>(view)->layout(width, height);
        return 0;
    } catch (...) {
        return 2;
    }
}

extern "C" PROBE_EXPORT int goldberry_litehtml_view_hit(void* view, float x, float y, char* reply, int capacity) noexcept {
    if (!view || !reply || capacity <= 0) {
        return -1;
    }
    try {
        return static_cast<RetainedView*>(view)->hit(x, y, reply, capacity);
    } catch (...) {
        return -1;
    }
}

extern "C" PROBE_EXPORT void goldberry_litehtml_view_close(void* view) noexcept {
    delete static_cast<RetainedView*>(view);
}
