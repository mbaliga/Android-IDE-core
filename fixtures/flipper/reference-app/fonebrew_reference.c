#include <furi.h>
#include <gui/gui.h>

static void draw_reference(Canvas* canvas, void* context) {
    UNUSED(context);
    canvas_clear(canvas);
    canvas_set_font(canvas, FontPrimary);
    canvas_draw_str(canvas, 6, 23, "Fonebrew reference");
    canvas_set_font(canvas, FontSecondary);
    canvas_draw_str(canvas, 6, 43, "Press Back to exit");
}

static void read_input(InputEvent* event, void* context) {
    FuriMessageQueue* queue = context;
    if(event->type == InputTypeShort && event->key == InputKeyBack) {
        furi_message_queue_put(queue, event, 0);
    }
}

int32_t fonebrew_reference_app(void* context) {
    UNUSED(context);
    FuriMessageQueue* queue = furi_message_queue_alloc(1, sizeof(InputEvent));
    ViewPort* view = view_port_alloc();
    view_port_draw_callback_set(view, draw_reference, NULL);
    view_port_input_callback_set(view, read_input, queue);

    Gui* gui = furi_record_open(RECORD_GUI);
    gui_add_view_port(gui, view, GuiLayerFullscreen);

    InputEvent event;
    furi_message_queue_get(queue, &event, FuriWaitForever);

    gui_remove_view_port(gui, view);
    view_port_free(view);
    furi_record_close(RECORD_GUI);
    furi_message_queue_free(queue);
    return 0;
}
