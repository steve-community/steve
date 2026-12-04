$(document).ready(function() {
    $('.dateTimePicker').datetimepicker({
        dateFormat: 'yy-mm-dd'
    });
    $('.dateTimePickerWithOffset').datetimepicker({
        dateFormat: 'yy-mm-dd',
        timeFormat: 'HH:mm Z',
        showTimezone: true
    });
});
